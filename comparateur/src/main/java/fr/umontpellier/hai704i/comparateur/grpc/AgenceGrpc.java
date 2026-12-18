package fr.umontpellier.hai704i.comparateur.grpc;

import fr.umontpellier.hai704i.comparateur.metier.*;
import fr.umontpellier.hai704i.contrats.agence.v1.ConsulterOffreRequete;
import fr.umontpellier.hai704i.contrats.agence.v1.EvenementRecherche;
import fr.umontpellier.hai704i.contrats.agence.v1.ObtenirPhotoRequete;
import fr.umontpellier.hai704i.contrats.agence.v1.RechercherOffresRequete;
import fr.umontpellier.hai704i.contrats.agence.v1.ReserverRequete;
import fr.umontpellier.hai704i.contrats.agence.v1.ServiceAgenceGrpc;
import fr.umontpellier.hai704i.contrats.hotel.v1.Date;
import fr.umontpellier.hai704i.contrats.hotel.v1.Personne;
import fr.umontpellier.hai704i.contrats.hotel.v1.Sejour;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ForwardingClientCall.SimpleForwardingClientCall;
import io.grpc.ForwardingClientCallListener.SimpleForwardingClientCallListener;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AgenceGrpc implements Agence, AutoCloseable {
    private static final Logger JOURNAL = LoggerFactory.getLogger(AgenceGrpc.class);

    private final String nom;
    private final ManagedChannel canal;
    private final ServiceAgenceGrpc.ServiceAgenceStub stub;
    private final ServiceAgenceGrpc.ServiceAgenceBlockingStub stubBloquant;
    private final Duration delai;

    public AgenceGrpc(String nom, ManagedChannel canal, Duration delai) {
        this.nom = nom;
        this.canal = canal;
        var correlation = correlation(nom);
        this.stub = ServiceAgenceGrpc.newStub(canal).withInterceptors(correlation);
        this.stubBloquant = ServiceAgenceGrpc.newBlockingStub(canal).withInterceptors(correlation);
        this.delai = delai;
    }

    /** C1 : joint l'identifiant de corrélation à chaque appel, et journalise le départ et l'issue. */
    private static ClientInterceptor correlation(String agence) {
        return new ClientInterceptor() {
            @Override
            public <Q, R> ClientCall<Q, R> interceptCall(MethodDescriptor<Q, R> methode, CallOptions options,
                                                           Channel suite) {
                String id = Correlation.courante();
                String nom = methode.getBareMethodName();
                return new SimpleForwardingClientCall<>(suite.newCall(methode, options)) {
                    @Override
                    public void start(Listener<R> reponse, Metadata entetes) {
                        if (id != null) {
                            entetes.put(Metadata.Key.of("correlation-id", Metadata.ASCII_STRING_MARSHALLER), id);
                        }
                        JOURNAL.info("[{}] comparateur appelle {} : {}, deadline : {}", id, agence, nom,
                                options.getDeadline());
                        super.start(new SimpleForwardingClientCallListener<>(reponse) {
                            @Override
                            public void onClose(Status statut, Metadata fin) {
                                JOURNAL.info("[{}] comparateur : {} de {} terminé : {}", id, nom, agence,
                                        statut.getCode());
                                super.onClose(statut, fin);
                            }
                        }, entetes);
                    }
                };
            }
        };
    }

    @Override
    public String nom() {
        return nom;
    }

    @Override
    public CompletableFuture<Void> rechercher(Recherche r, Ecouteur ecouteur) {
        var fin = new CompletableFuture<Void>();
        stub.withDeadlineAfter(delai.toMillis(), TimeUnit.MILLISECONDS).rechercherOffres(
                RechercherOffresRequete.newBuilder().setSejour(sejour(r)).build(),
                new StreamObserver<>() {
                    @Override
                    public void onNext(EvenementRecherche e) {
                        if (e.hasOffre()) {
                            var o = e.getOffre();
                            ecouteur.offre(new OffreComparee(nom, o.getId(), o.getHotel(), o.getTypeChambre(),
                                    o.getNbLits(), o.getPrixSejour().getCentimes(), o.getAUnePhoto()));
                        } else if (e.hasEchec()) {
                            var x = e.getEchec();
                            ecouteur.echec(new EchecRecherche(nom, x.getHotel(), x.getPanne(), x.getRaison()));
                        }
                    }

                    @Override
                    public void onError(Throwable t) {
                        fin.completeExceptionally(traduire(Status.fromThrowable(t)));
                    }

                    @Override
                    public void onCompleted() {
                        fin.complete(null);
                    }
                });
        return fin;
    }

    @Override
    public Fiche consulter(String offreId, Recherche r) {
        var rep = appeler(() -> bloquant().consulterOffre(ConsulterOffreRequete.newBuilder()
                .setOffreId(offreId).setSejour(sejour(r)).build()));
        var o = rep.getOffre();
        return new Fiche(rep.getHotel().getNom(), rep.getHotel().getAdresse().getVille(), rep.getHotel().getCategorie(),
                o.getTypeChambre(), o.getNbLits(), o.getPrixSejour().getCentimes(), o.getAUnePhoto());
    }

    @Override
    public Photo photo(String offreId) {
        var p = appeler(() -> bloquant().obtenirPhoto(ObtenirPhotoRequete.newBuilder().setOffreId(offreId).build()))
                .getPhoto();
        return new Photo(p.getContenu().toByteArray(), p.getTypeMedia());
    }

    @Override
    public Confirmation reserver(DemandeReservation d) {
        var rep = appeler(() -> bloquant().reserver(ReserverRequete.newBuilder()
                .setCleIdempotence(d.cleIdempotence())
                .setOffreId(d.offreId())
                .setSejour(sejour(d.sejour()))
                .setClient(Personne.newBuilder().setNom(d.client().nom()).setPrenom(d.client().prenom()))
                .build()));
        return new Confirmation(rep.getReservation().getReference(), rep.getHotel(),
                rep.getReservation().getPrix().getCentimes(), rep.getDejaTraitee());
    }

    private ServiceAgenceGrpc.ServiceAgenceBlockingStub bloquant() {
        return stubBloquant.withDeadlineAfter(delai.toMillis(), TimeUnit.MILLISECONDS);
    }

    private <T> T appeler(Supplier<T> appel) {
        try {
            return appel.get();
        } catch (StatusRuntimeException e) {
            throw traduire(e.getStatus());
        }
    }

    RuntimeException traduire(Status s) {
        String detail = s.getDescription() == null ? s.getCode().toString() : s.getDescription();
        return switch (s.getCode()) {
            case INVALID_ARGUMENT, NOT_FOUND, FAILED_PRECONDITION, ALREADY_EXISTS, PERMISSION_DENIED ->
                    new RefusAgence(nom + " refuse : " + detail);
            case UNAVAILABLE -> new AgenceIndisponible(nom + " injoignable ou indisponible : " + detail);
            case DEADLINE_EXCEEDED -> new AgenceIndisponible(nom + " trop lente (délai de " + delai.toSeconds() + " s dépassé)");
            default -> new AgenceEnPanne(nom + " en panne : " + detail);
        };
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
