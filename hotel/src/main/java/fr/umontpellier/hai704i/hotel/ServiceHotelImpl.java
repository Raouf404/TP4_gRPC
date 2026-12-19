package fr.umontpellier.hai704i.hotel;

import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class ServiceHotelImpl extends ServiceHotelGrpc.ServiceHotelImplBase {
    private final HotelConfig config;
    private final Catalogue catalogue;
    private final Reservations reservations;

    /** Vérifier puis enregistrer se font sous ce verrou : deux demandes sur la même chambre passent l'une après l'autre. */
    private final Object verrou = new Object();

    private static final String HOTELIER = "hotelier";

    /** Taille des colonnes de la table RESERVATION (255 par défaut en JPA). */
    private static final int TAILLE_MAX = 255;

    private record Fermee(String offreId, LocalDate debut, LocalDate fin) {}

    // shortcut: fermetures en mémoire, perdues au redémarrage ; les persister (comme les réservations) si le bonus devait durer.
    private final List<Fermee> fermetures = new ArrayList<>();

    ServiceHotelImpl(HotelConfig config, Catalogue catalogue, Reservations reservations) {
        this.config = config;
        this.catalogue = catalogue;
        this.reservations = reservations;
    }

    @Override
    public void rechercherOffres(RechercherOffresRequete req, StreamObserver<RechercherOffresReponse> out) {
        try {
            var partenaire = IdentiteAgence.PARTENAIRE.get();
            Periode p = periode(req.hasSejour() ? req.getSejour() : null);
            int personnes = req.getSejour().getNbPersonnes();
            // prix_max absent = pas de plafond ; présent à 0 = plafond à 0
            var plafond = req.hasPrixMax() ? req.getPrixMax().getCentimes() : Long.MAX_VALUE;
            var rep = RechercherOffresReponse.newBuilder().setHotel(hotel());
            catalogue.toutes().stream()
                    .filter(c -> c.nbLits() >= personnes)
                    .filter(c -> partenaire.prix(c.prixNuitCentimes()) * p.nuits() <= plafond)
                    .filter(c -> !reservations.chambrePrise(c.id(), p.arrivee(), p.depart()))
                    .filter(c -> !fermee(c.id(), p.arrivee(), p.depart()))
                    .forEach(c -> rep.addOffres(offre(c, p.nuits(), partenaire)));
            out.onNext(rep.build());
            out.onCompleted();
        } catch (StatusRuntimeException e) {
            out.onError(e);
        }
    }

    @Override
    public void consulterOffre(ConsulterOffreRequete req, StreamObserver<ConsulterOffreReponse> out) {
        try {
            var partenaire = IdentiteAgence.PARTENAIRE.get();
            Periode p = periode(req.hasSejour() ? req.getSejour() : null);
            var chambre = catalogue.parId(req.getOffreId())
                    .orElseThrow(() -> Status.NOT_FOUND.withDescription("offre inconnue : " + req.getOffreId()).asRuntimeException());
            out.onNext(ConsulterOffreReponse.newBuilder().setHotel(hotel())
                    .setOffre(offre(chambre, p.nuits(), partenaire)).build());
            out.onCompleted();
        } catch (StatusRuntimeException e) {
            out.onError(e);
        }
    }

    @Override
    public void obtenirPhoto(ObtenirPhotoRequete req, StreamObserver<ObtenirPhotoReponse> out) {
        var chambre = catalogue.parId(req.getOffreId()).orElse(null);
        if (chambre == null || chambre.photo().isBlank()) {
            out.onError(Status.NOT_FOUND.withDescription("pas de photo pour l'offre " + req.getOffreId()).asRuntimeException());
            return;
        }
        try {
            Path fichier = config.photos().resolve(chambre.photo());
            var photo = Photo.newBuilder()
                    .setContenu(com.google.protobuf.ByteString.copyFrom(Files.readAllBytes(fichier)))
                    .setTypeMedia(Files.probeContentType(fichier) != null ? Files.probeContentType(fichier) : "application/octet-stream");
            out.onNext(ObtenirPhotoReponse.newBuilder().setPhoto(photo).build());
            out.onCompleted();
        } catch (IOException e) {
            out.onError(Status.INTERNAL.withDescription("photo illisible").asRuntimeException());
        }
    }

    // -----------------------------------------------------------------------------------------------------
    // A3.2 : réserver, et rejouer sans doublon
    // -----------------------------------------------------------------------------------------------------

    @Override
    public void reserver(ReserverRequete req, StreamObserver<ReserverReponse> out) {
        try {
            String agence = IdentiteAgence.AGENCE.get();
            var partenaire = IdentiteAgence.PARTENAIRE.get();
            if (!partenaire.peutReserver()) {
                throw Status.PERMISSION_DENIED
                        .withDescription("l'agence " + agence + " n'est pas autorisée à réserver").asRuntimeException();
            }

            // 1. Demande bien formée ? (indépendant de l'état de l'hôtel)
            String cle = req.getCleIdempotence().strip();
            String nom = req.getClient().getNom().strip();
            String prenom = req.getClient().getPrenom().strip();
            if (cle.isEmpty()) {
                throw invalide("cle_idempotence obligatoire");
            }
            if (!req.hasClient() || nom.isEmpty() || prenom.isEmpty()) {
                throw invalide("client : nom et prénom obligatoires");
            }
            if (Math.max(cle.length(), Math.max(nom.length(), prenom.length())) > TAILLE_MAX) {
                throw invalide("cle_idempotence, nom et prénom : " + TAILLE_MAX + " caractères au plus");
            }
            Periode p = periode(req.hasSejour() ? req.getSejour() : null);
            int personnes = req.getSejour().getNbPersonnes();

            ReserverReponse reponse;
            synchronized (verrou) {
                // 2. La clé d'abord : un rejeu ne doit pas buter sur la chambre… qu'il a lui-même prise.
                var dejaFaite = reservations.parCle(agence, cle);
                if (dejaFaite.isPresent()) {
                    var r = dejaFaite.get();
                    if (!r.memeDemande(req.getOffreId(), p.arrivee(), p.depart(), personnes, nom, prenom)) {
                        throw Status.ALREADY_EXISTS
                                .withDescription("clé déjà employée pour une autre demande : en tirer une nouvelle")
                                .asRuntimeException();
                    }
                    reponse = ReserverReponse.newBuilder().setReservation(versContrat(r)).setDejaTraitee(true).build();
                } else {
                    // 3. Nouvelle demande : l'offre existe ? la chambre convient ? elle est libre ?
                    var chambre = catalogue.parId(req.getOffreId())
                            .orElseThrow(() -> Status.NOT_FOUND
                                    .withDescription("offre inconnue : " + req.getOffreId()).asRuntimeException());
                    if (personnes > chambre.nbLits()) {
                        throw invalide("nombre de personnes impossible : " + chambre.nbLits() + " lits au plus");
                    }
                    if (reservations.chambrePrise(chambre.id(), p.arrivee(), p.depart())
                            || fermee(chambre.id(), p.arrivee(), p.depart())) {
                        throw Status.FAILED_PRECONDITION
                                .withDescription("chambre déjà réservée pour au moins une de ces nuits").asRuntimeException();
                    }
                    // 4. Créer, avec la clé, dans la même ligne de la base.
                    var r = reservations.enregistrer(new Reservation(nouvelleReference(), agence, cle, chambre.id(),
                            p.arrivee(), p.depart(), personnes, nom, prenom,
                            partenaire.prix(chambre.prixNuitCentimes()) * p.nuits()));
                    reponse = ReserverReponse.newBuilder().setReservation(versContrat(r)).setDejaTraitee(false).build();
                }
            }
            out.onNext(reponse);
            out.onCompleted();
        } catch (StatusRuntimeException e) {
            out.onError(e);
        }
    }

    @Override
    public StreamObserver<Fermeture> declarerFermetures(StreamObserver<BilanFermetures> out) {
        if (!HOTELIER.equals(IdentiteAgence.AGENCE.get())) {
            out.onError(Status.PERMISSION_DENIED.withDescription("réservé à l'hôtelier").asRuntimeException());
            return new StreamObserver<>() {
                public void onNext(Fermeture f) {}
                public void onError(Throwable t) {}
                public void onCompleted() {}
            };
        }
        var recues = new ArrayList<Fermee>();
        return new StreamObserver<>() {
            boolean refuse;

            @Override
            public void onNext(Fermeture f) {
                if (refuse) {
                    return;
                }
                try {
                    var p = periode(Sejour.newBuilder().setArrivee(f.getDebut()).setDepart(f.getFin()).setNbPersonnes(1).build());
                    if (catalogue.parId(f.getOffreId()).isEmpty()) {
                        throw Status.NOT_FOUND.withDescription("offre inconnue : " + f.getOffreId()).asRuntimeException();
                    }
                    recues.add(new Fermee(f.getOffreId(), p.arrivee(), p.depart()));
                } catch (StatusRuntimeException e) {
                    refuse = true;
                    out.onError(e);
                }
            }

            @Override
            public void onError(Throwable t) {
                // le client a annulé : rien n'est appliqué
            }

            @Override
            public void onCompleted() {
                if (refuse) {
                    return;
                }
                synchronized (verrou) {
                    fermetures.addAll(recues);
                }
                out.onNext(BilanFermetures.newBuilder().setRecues(recues.size()).build());
                out.onCompleted();
            }
        };
    }

    private boolean fermee(String offreId, LocalDate arrivee, LocalDate depart) {
        synchronized (verrou) {
            return fermetures.stream().anyMatch(f -> f.offreId().equals(offreId)
                    && f.debut().isBefore(depart) && f.fin().isAfter(arrivee));
        }
    }

    // -----------------------------------------------------------------------------------------------------

    private Hotel hotel() {
        return Hotel.newBuilder().setNom(config.nom()).setCategorie(config.categorie())
                .setAdresse(Adresse.newBuilder().setPays(config.pays()).setVille(config.ville())
                        .setRue(config.rue()).setNumero(config.numero()))
                .build();
    }

    /** L'offre au prix PARTENAIRE de l'agence qui appelle ; le prix de base n'en sort jamais. */
    private Offre offre(Chambre c, long nuits, Partenaires.Partenaire partenaire) {
        return Offre.newBuilder().setId(c.id()).setTypeChambre(c.type()).setNbLits(c.nbLits())
                .setPrixSejour(euros(partenaire.prix(c.prixNuitCentimes()) * nuits))
                .setAUnePhoto(!c.photo().isBlank()).setAnnulationGratuite(config.annulationGratuite()).build();
    }

    private fr.umontpellier.hai704i.contrats.hotel.v1.Reservation versContrat(Reservation r) {
        return fr.umontpellier.hai704i.contrats.hotel.v1.Reservation.newBuilder()
                .setReference(r.reference())
                .setOffreId(r.offreId())
                .setSejour(Sejour.newBuilder().setArrivee(date(r.arrivee())).setDepart(date(r.depart()))
                        .setNbPersonnes(r.nbPersonnes()))
                .setClient(Personne.newBuilder().setNom(r.nom()).setPrenom(r.prenom()))
                .setPrix(euros(r.prixCentimes()))
                .build();
    }

    private static Montant euros(long centimes) {
        return Montant.newBuilder().setCentimes(centimes).setDevise("EUR").build();
    }

    private static Date date(LocalDate d) {
        return Date.newBuilder().setAnnee(d.getYear()).setMois(d.getMonthValue()).setJour(d.getDayOfMonth()).build();
    }

    private static String nouvelleReference() {
        return "R-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private record Periode(LocalDate arrivee, LocalDate depart, long nuits) {}

    private static Periode periode(Sejour s) {
        if (s == null || !s.hasArrivee() || !s.hasDepart() || s.getNbPersonnes() <= 0) {
            throw invalide("séjour incomplet : arrivée, départ et nb_personnes > 0 requis");
        }
        try {
            LocalDate a = LocalDate.of(s.getArrivee().getAnnee(), s.getArrivee().getMois(), s.getArrivee().getJour());
            LocalDate d = LocalDate.of(s.getDepart().getAnnee(), s.getDepart().getMois(), s.getDepart().getJour());
            if (!d.isAfter(a)) {
                throw invalide("le départ doit suivre l'arrivée");
            }
            return new Periode(a, d, ChronoUnit.DAYS.between(a, d));
        } catch (DateTimeException e) {
            throw invalide("date impossible");
        }
    }

    private static StatusRuntimeException invalide(String msg) {
        return Status.INVALID_ARGUMENT.withDescription(msg).asRuntimeException();
    }
}
