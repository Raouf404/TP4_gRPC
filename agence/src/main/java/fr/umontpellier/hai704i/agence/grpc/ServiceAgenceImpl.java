package fr.umontpellier.hai704i.agence.grpc;

import fr.umontpellier.hai704i.agence.metier.Agence;
import fr.umontpellier.hai704i.agence.metier.IdentifiantOffre;
import fr.umontpellier.hai704i.agence.metier.Recherche;
import fr.umontpellier.hai704i.agence.metier.ReponseHotel;
import fr.umontpellier.hai704i.contrats.agence.v1.*;
import fr.umontpellier.hai704i.contrats.hotel.v1.Montant;
import fr.umontpellier.hai704i.contrats.hotel.v1.Sejour;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServiceAgenceImpl extends ServiceAgenceGrpc.ServiceAgenceImplBase {
    private static final Logger JOURNAL = LoggerFactory.getLogger(ServiceAgenceImpl.class);

    private final Agence agence;
    private final Map<String, HotelGrpc> hotels;

    public ServiceAgenceImpl(List<HotelGrpc> hotels) {
        this.agence = new Agence(hotels);
        this.hotels = hotels.stream().collect(Collectors.toMap(HotelGrpc::id, Function.identity()));
    }

    @Override
    public void rechercherOffres(RechercherOffresRequete req, StreamObserver<EvenementRecherche> out) {
        var flux = (ServerCallStreamObserver<EvenementRecherche>) out;
        var annulee = new AtomicBoolean();
        flux.setOnCancelHandler(() -> {
            annulee.set(true);
            JOURNAL.info("recherche annulée par le comparateur : plus rien n'est envoyé");
        });

        Recherche recherche;
        try {
            recherche = recherche(req.hasSejour() ? req.getSejour() : null);
        } catch (StatusRuntimeException e) {
            out.onError(e);
            return;
        }

        agence.rechercherAuFilDeLeau(recherche, reponse -> envoyer(flux, annulee, reponse))
                .whenComplete((fin, erreur) -> {
                    synchronized (flux) {
                        if (!annulee.get()) {
                            flux.onCompleted();
                        }
                    }
                });
    }

    private static void envoyer(ServerCallStreamObserver<EvenementRecherche> flux, AtomicBoolean annulee,
                                ReponseHotel reponse) {
        synchronized (flux) {
            if (annulee.get() || flux.isCancelled()) {
                return;
            }
            if (reponse.echec() != null) {
                var e = reponse.echec();
                flux.onNext(EvenementRecherche.newBuilder().setEchec(EchecHotel.newBuilder()
                        .setHotel(reponse.hotel())
                        .setPanne(e.cause().panne)
                        .setRaison(e.cause().libelle + " (" + e.detail() + ")")).build());
                return;
            }
            reponse.offres().forEach(o -> flux.onNext(EvenementRecherche.newBuilder().setOffre(OffreAgence.newBuilder()
                    .setId(new IdentifiantOffre(reponse.hotelId(), o.id()).toString())
                    .setHotel(reponse.hotel())
                    .setTypeChambre(o.typeChambre())
                    .setNbLits(o.nbLits())
                    .setPrixSejour(Montant.newBuilder().setCentimes(o.prixCentimes()).setDevise("EUR"))
                    .setAUnePhoto(o.aUnePhoto())).build()));
        }
    }

    @Override
    public void consulterOffre(ConsulterOffreRequete req, StreamObserver<ConsulterOffreReponse> out) {
        relayer(out, () -> {
            var id = identifiant(req.getOffreId());
            var hotel = hotel(id);
            var rep = hotel.consulter(id.offreId(), req.getSejour());
            var o = rep.getOffre();
            return ConsulterOffreReponse.newBuilder()
                    .setHotel(rep.getHotel())
                    .setOffre(OffreAgence.newBuilder().setId(id.toString()).setHotel(hotel.nom())
                            .setTypeChambre(o.getTypeChambre()).setNbLits(o.getNbLits())
                            .setPrixSejour(o.getPrixSejour()).setAUnePhoto(o.getAUnePhoto()))
                    .build();
        });
    }

    @Override
    public void obtenirPhoto(ObtenirPhotoRequete req, StreamObserver<ObtenirPhotoReponse> out) {
        relayer(out, () -> {
            var id = identifiant(req.getOffreId());
            return ObtenirPhotoReponse.newBuilder().setPhoto(hotel(id).photo(id.offreId()).getPhoto()).build();
        });
    }

    @Override
    public void reserver(ReserverRequete req, StreamObserver<ReserverReponse> out) {
        relayer(out, () -> {
            var id = identifiant(req.getOffreId());
            var hotel = hotel(id);
            var rep = hotel.reserver(fr.umontpellier.hai704i.contrats.hotel.v1.ReserverRequete.newBuilder()
                    .setCleIdempotence(req.getCleIdempotence())
                    .setOffreId(id.offreId())
                    .setSejour(req.getSejour())
                    .setClient(req.getClient())
                    .build());
            return ReserverReponse.newBuilder()
                    .setHotel(hotel.nom())
                    .setReservation(rep.getReservation().toBuilder().setOffreId(id.toString()))
                    .setDejaTraitee(rep.getDejaTraitee())
                    .build();
        });
    }

    private static <T> void relayer(StreamObserver<T> out, Supplier<T> appel) {
        try {
            out.onNext(appel.get());
            out.onCompleted();
        } catch (StatusRuntimeException e) {
            out.onError(pourLeComparateur(e.getStatus()).asRuntimeException());
        }
    }

    static Status pourLeComparateur(Status s) {
        return switch (s.getCode()) {
            case INVALID_ARGUMENT, NOT_FOUND, FAILED_PRECONDITION, ALREADY_EXISTS, PERMISSION_DENIED -> s;
            case DEADLINE_EXCEEDED, UNAVAILABLE -> Status.UNAVAILABLE
                    .withDescription("hôtel injoignable ou trop lent : réessayer avec la même clé");
            case CANCELLED -> s;
            default -> Status.INTERNAL.withDescription("échec côté hôtel : " + s.getCode());
        };
    }

    private static IdentifiantOffre identifiant(String texte) {
        try {
            return IdentifiantOffre.lire(texte);
        } catch (IllegalArgumentException e) {
            throw Status.INVALID_ARGUMENT.withDescription(e.getMessage()).asRuntimeException();
        }
    }

    private HotelGrpc hotel(IdentifiantOffre id) {
        var hotel = hotels.get(id.hotelId());
        if (hotel == null) {
            throw Status.NOT_FOUND.withDescription("hôtel inconnu de l'agence : " + id.hotelId()).asRuntimeException();
        }
        return hotel;
    }

    private static Recherche recherche(Sejour s) {
        if (s == null || !s.hasArrivee() || !s.hasDepart() || s.getNbPersonnes() <= 0) {
            throw Status.INVALID_ARGUMENT
                    .withDescription("séjour incomplet : arrivée, départ et nb_personnes > 0 requis").asRuntimeException();
        }
        try {
            var a = LocalDate.of(s.getArrivee().getAnnee(), s.getArrivee().getMois(), s.getArrivee().getJour());
            var d = LocalDate.of(s.getDepart().getAnnee(), s.getDepart().getMois(), s.getDepart().getJour());
            if (!d.isAfter(a)) {
                throw Status.INVALID_ARGUMENT.withDescription("le départ doit suivre l'arrivée").asRuntimeException();
            }
            return new Recherche(a, d, s.getNbPersonnes());
        } catch (DateTimeException e) {
            throw Status.INVALID_ARGUMENT.withDescription("date impossible").asRuntimeException();
        }
    }
}
