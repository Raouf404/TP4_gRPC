package fr.umontpellier.hai704i.agence.grpc;

import fr.umontpellier.hai704i.agence.metier.*;
import fr.umontpellier.hai704i.agence.metier.Offre;
import fr.umontpellier.hai704i.agence.metier.Echec.Cause;
import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall.SimpleForwardingClientCall;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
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
    private final String id;
    private final String nom;
    private final ManagedChannel canal;
    private final ServiceHotelGrpc.ServiceHotelStub stub;
    private final ServiceHotelGrpc.ServiceHotelBlockingStub stubBloquant;
    private final Duration delai;

    /** C1 : recopie vers l'hôtel l'identifiant de l'appel en cours, lu au moment de l'appel. */
    private static final ClientInterceptor CORRELATION = new ClientInterceptor() {
        @Override
        public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> methode, CallOptions options, Channel suite) {
            String id = Correlation.ID.get();
            return new SimpleForwardingClientCall<>(suite.newCall(methode, options)) {
                @Override
                public void start(Listener<R> reponse, Metadata entetes) {
                    if (id != null) { // null en mode démonstration, sans appelant
                        entetes.put(Correlation.ENTETE, id);
                    }
                    super.start(reponse, entetes);
                }
            };
        }
    };

    public HotelGrpc(String nom, ManagedChannel canal, String agenceId, String secret, Duration delai) {
        this(nom, nom, canal, agenceId, secret, delai);
    }

    public HotelGrpc(String id, String nom, ManagedChannel canal, String agenceId, String secret, Duration delai) {
        var entetes = new Metadata();
        entetes.put(Metadata.Key.of("agence-id", Metadata.ASCII_STRING_MARSHALLER), agenceId);
        entetes.put(Metadata.Key.of("agence-secret", Metadata.ASCII_STRING_MARSHALLER), secret);
        var avecEntetes = MetadataUtils.newAttachHeadersInterceptor(entetes);
        this.id = id;
        this.nom = nom;
        this.canal = canal;
        this.stub = ServiceHotelGrpc.newStub(canal).withInterceptors(avecEntetes, CORRELATION);
        this.stubBloquant = ServiceHotelGrpc.newBlockingStub(canal).withInterceptors(avecEntetes, CORRELATION);
        this.delai = delai;
    }

    @Override
    public String id() {
        return id;
    }

    public String nom() {
        return nom;
    }

    @Override
    public CompletableFuture<ReponseHotel> rechercher(Recherche r) {
        var resultat = new CompletableFuture<ReponseHotel>();
        var requete = RechercherOffresRequete.newBuilder().setSejour(sejour(r)).build();
        stub.withDeadlineAfter(delai.toMillis(), TimeUnit.MILLISECONDS)
                .rechercherOffres(requete, new StreamObserver<>() {
                    @Override
                    public void onNext(RechercherOffresReponse reponse) {
                        var offres = reponse.getOffresList().stream()
                                .map(o -> new Offre(o.getId(), o.getTypeChambre(), o.getNbLits(),
                                        o.getPrixSejour().getCentimes(), o.getAUnePhoto()))
                                .toList();
                        resultat.complete(new ReponseHotel(id, nom, offres, null));
                    }

                    @Override
                    public void onError(Throwable t) {
                        resultat.complete(new ReponseHotel(id, nom, List.of(), traduire(Status.fromThrowable(t))));
                    }

                    @Override
                    public void onCompleted() {
                    }
                });
        return resultat;
    }

    public ConsulterOffreReponse consulter(String offreId, Sejour sejour) {
        return bloquant().consulterOffre(ConsulterOffreRequete.newBuilder().setOffreId(offreId).setSejour(sejour).build());
    }

    public ObtenirPhotoReponse photo(String offreId) {
        return bloquant().obtenirPhoto(ObtenirPhotoRequete.newBuilder().setOffreId(offreId).build());
    }

    public ReserverReponse reserver(ReserverRequete requete) {
        return bloquant().reserver(requete);
    }

    private ServiceHotelGrpc.ServiceHotelBlockingStub bloquant() {
        return stubBloquant.withDeadlineAfter(delai.toMillis(), TimeUnit.MILLISECONDS);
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

    private static Sejour sejour(Recherche r) {
        return Sejour.newBuilder().setArrivee(date(r.arrivee())).setDepart(date(r.depart()))
                .setNbPersonnes(r.personnes()).build();
    }

    private static Date date(LocalDate d) {
        return Date.newBuilder().setAnnee(d.getYear()).setMois(d.getMonthValue()).setJour(d.getDayOfMonth()).build();
    }

    @Override
    public void close() {
        canal.shutdown();
    }
}
