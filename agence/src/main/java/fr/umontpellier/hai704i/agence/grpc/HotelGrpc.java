package fr.umontpellier.hai704i.agence.grpc;

import fr.umontpellier.hai704i.agence.metier.*;
import fr.umontpellier.hai704i.agence.metier.Offre;
import fr.umontpellier.hai704i.agence.metier.Echec.Cause;
import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class HotelGrpc implements fr.umontpellier.hai704i.agence.metier.Hotel, AutoCloseable {
    private final String nom;
    private final ManagedChannel canal;
    private final ServiceHotelGrpc.ServiceHotelStub stub;
    private final Duration delai;

    public HotelGrpc(String nom, ManagedChannel canal, String agenceId, String secret, Duration delai) {
        var entetes = new Metadata();
        entetes.put(Metadata.Key.of("agence-id", Metadata.ASCII_STRING_MARSHALLER), agenceId);
        entetes.put(Metadata.Key.of("agence-secret", Metadata.ASCII_STRING_MARSHALLER), secret);
        this.nom = nom;
        this.canal = canal;
        this.stub = ServiceHotelGrpc.newStub(canal)
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(entetes));
        this.delai = delai;
    }

    @Override
    public CompletableFuture<ReponseHotel> rechercher(Recherche r) {
        var resultat = new CompletableFuture<ReponseHotel>();
        var requete = RechercherOffresRequete.newBuilder()
                .setSejour(Sejour.newBuilder().setArrivee(date(r.arrivee())).setDepart(date(r.depart()))
                        .setNbPersonnes(r.personnes()))
                .build();
        stub.withDeadlineAfter(delai.toMillis(), TimeUnit.MILLISECONDS)
                .rechercherOffres(requete, new StreamObserver<>() {
                    @Override
                    public void onNext(RechercherOffresReponse reponse) {
                        var offres = reponse.getOffresList().stream()
                                .map(o -> new Offre(o.getId(), o.getTypeChambre(), o.getNbLits(),
                                        o.getPrixSejour().getCentimes()))
                                .toList();
                        resultat.complete(new ReponseHotel(nom, offres, null));
                    }

                    @Override
                    public void onError(Throwable t) {
                        resultat.complete(new ReponseHotel(nom, List.of(), traduire(Status.fromThrowable(t))));
                    }

                    @Override
                    public void onCompleted() {
                    }
                });
        return resultat;
    }

    static Echec traduire(Status statut) {
        Cause cause = switch (statut.getCode()) {
            case DEADLINE_EXCEEDED -> Cause.TROP_LENT;
            case UNAVAILABLE -> Cause.INJOIGNABLE;
            case UNAUTHENTICATED, PERMISSION_DENIED -> Cause.ACCES_REFUSE;
            case INVALID_ARGUMENT -> Cause.DEMANDE_REFUSEE;
            case NOT_FOUND -> Cause.OFFRE_INCONNUE;
            case FAILED_PRECONDITION -> Cause.CHAMBRE_PRISE;
            case ALREADY_EXISTS -> Cause.CLE_REUTILISEE;
            default -> Cause.PANNE_HOTEL;
        };
        var description = statut.getDescription();
        return new Echec(cause, statut.getCode() + (description == null ? "" : " : " + description));
    }

    private static Date date(LocalDate d) {
        return Date.newBuilder().setAnnee(d.getYear()).setMois(d.getMonthValue()).setJour(d.getDayOfMonth()).build();
    }

    @Override
    public void close() {
        canal.shutdown();
    }
}
