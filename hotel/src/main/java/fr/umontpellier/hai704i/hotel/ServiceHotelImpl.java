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
import org.springframework.stereotype.Service;

@Service
class ServiceHotelImpl extends ServiceHotelGrpc.ServiceHotelImplBase {
    private final HotelConfig config;
    private final Catalogue catalogue;

    ServiceHotelImpl(HotelConfig config, Catalogue catalogue) {
        this.config = config;
        this.catalogue = catalogue;
    }

    @Override
    public void rechercherOffres(RechercherOffresRequete req, StreamObserver<RechercherOffresReponse> out) {
        try {
            long nuits = nuits(req.hasSejour() ? req.getSejour() : null);
            int personnes = req.getSejour().getNbPersonnes();
            // prix_max absent = pas de plafond ; présent à 0 = plafond à 0
            var plafond = req.hasPrixMax() ? req.getPrixMax().getCentimes() : Long.MAX_VALUE;
            var rep = RechercherOffresReponse.newBuilder().setHotel(hotel());
            catalogue.toutes().stream()
                    .filter(c -> c.nbLits() >= personnes && c.prixNuitCentimes() * nuits <= plafond)
                    .forEach(c -> rep.addOffres(offre(c, nuits)));
            out.onNext(rep.build());
            out.onCompleted();
        } catch (StatusRuntimeException e) {
            out.onError(e);
        }
    }

    @Override
    public void consulterOffre(ConsulterOffreRequete req, StreamObserver<ConsulterOffreReponse> out) {
        try {
            long nuits = nuits(req.hasSejour() ? req.getSejour() : null);
            var chambre = catalogue.parId(req.getOffreId())
                    .orElseThrow(() -> Status.NOT_FOUND.withDescription("offre inconnue : " + req.getOffreId()).asRuntimeException());
            out.onNext(ConsulterOffreReponse.newBuilder().setHotel(hotel()).setOffre(offre(chambre, nuits)).build());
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

    private Hotel hotel() {
        return Hotel.newBuilder().setNom(config.nom()).setCategorie(config.categorie())
                .setAdresse(Adresse.newBuilder().setPays(config.pays()).setVille(config.ville())
                        .setRue(config.rue()).setNumero(config.numero()))
                .build();
    }

    private Offre offre(Chambre c, long nuits) {
        return Offre.newBuilder().setId(c.id()).setTypeChambre(c.type()).setNbLits(c.nbLits())
                .setPrixSejour(Montant.newBuilder().setCentimes(c.prixNuitCentimes() * nuits).setDevise("EUR"))
                .setAUnePhoto(!c.photo().isBlank()).build();
    }

    private static long nuits(Sejour s) {
        if (s == null || !s.hasArrivee() || !s.hasDepart() || s.getNbPersonnes() <= 0) {
            throw invalide("séjour incomplet : arrivée, départ et nb_personnes > 0 requis");
        }
        try {
            LocalDate a = LocalDate.of(s.getArrivee().getAnnee(), s.getArrivee().getMois(), s.getArrivee().getJour());
            LocalDate d = LocalDate.of(s.getDepart().getAnnee(), s.getDepart().getMois(), s.getDepart().getJour());
            if (!d.isAfter(a)) {
                throw invalide("le départ doit suivre l'arrivée");
            }
            return ChronoUnit.DAYS.between(a, d);
        } catch (DateTimeException e) {
            throw invalide("date impossible");
        }
    }

    private static StatusRuntimeException invalide(String msg) {
        return Status.INVALID_ARGUMENT.withDescription(msg).asRuntimeException();
    }

}
