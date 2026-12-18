package fr.umontpellier.hai704i.agence;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.agence.grpc.Correlation;
import fr.umontpellier.hai704i.agence.grpc.HotelGrpc;
import fr.umontpellier.hai704i.agence.grpc.ServiceAgenceImpl;
import fr.umontpellier.hai704i.agence.metier.IdentifiantOffre;
import fr.umontpellier.hai704i.contrats.agence.v1.*;
import fr.umontpellier.hai704i.contrats.hotel.v1.Date;
import fr.umontpellier.hai704i.contrats.hotel.v1.Montant;
import fr.umontpellier.hai704i.contrats.hotel.v1.Offre;
import fr.umontpellier.hai704i.contrats.hotel.v1.Personne;
import fr.umontpellier.hai704i.contrats.hotel.v1.RechercherOffresReponse;
import fr.umontpellier.hai704i.contrats.hotel.v1.Reservation;
import fr.umontpellier.hai704i.contrats.hotel.v1.Sejour;
import fr.umontpellier.hai704i.contrats.hotel.v1.ServiceHotelGrpc;
import io.grpc.Context;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ServiceAgenceTest {
    static final Sejour SEJOUR = Sejour.newBuilder()
            .setArrivee(Date.newBuilder().setAnnee(2027).setMois(4).setJour(10))
            .setDepart(Date.newBuilder().setAnnee(2027).setMois(4).setJour(12))
            .setNbPersonnes(2).build();

    static final List<String> CLES_RECUES = Collections.synchronizedList(new ArrayList<>());

    static class FauxHotel extends ServiceHotelGrpc.ServiceHotelImplBase {
        final long attenteMs;
        final Status erreur;
        final AtomicBoolean annulationVue = new AtomicBoolean();
        final CountDownLatch fini = new CountDownLatch(1);
        final boolean repondre;

        FauxHotel(long attenteMs, Status erreur, boolean repondre) {
            this.attenteMs = attenteMs;
            this.erreur = erreur;
            this.repondre = repondre;
        }

        @Override
        public void rechercherOffres(fr.umontpellier.hai704i.contrats.hotel.v1.RechercherOffresRequete req,
                                     StreamObserver<RechercherOffresReponse> out) {
            new Thread(() -> {
                try {
                    Thread.sleep(attenteMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                annulationVue.set(((ServerCallStreamObserver<?>) out).isCancelled());
                fini.countDown();
                if (!repondre || annulationVue.get()) {
                    return;
                }
                if (erreur != null) {
                    out.onError(erreur.asRuntimeException());
                    return;
                }
                out.onNext(RechercherOffresReponse.newBuilder().addOffres(Offre.newBuilder().setId("1")
                        .setTypeChambre("double").setNbLits(2)
                        .setPrixSejour(Montant.newBuilder().setCentimes(10000).setDevise("EUR"))).build());
                out.onCompleted();
            }).start();
        }

        @Override
        public void reserver(fr.umontpellier.hai704i.contrats.hotel.v1.ReserverRequete req,
                             StreamObserver<fr.umontpellier.hai704i.contrats.hotel.v1.ReserverReponse> out) {
            boolean rejeu = CLES_RECUES.contains(req.getCleIdempotence());
            CLES_RECUES.add(req.getCleIdempotence());
            out.onNext(fr.umontpellier.hai704i.contrats.hotel.v1.ReserverReponse.newBuilder()
                    .setReservation(Reservation.newBuilder().setReference("R-1").setOffreId(req.getOffreId()))
                    .setDejaTraitee(rejeu).build());
            out.onCompleted();
        }
    }

    static HotelGrpc hotel(String id, FauxHotel faux) throws Exception {
        String nom = id + "-" + UUID.randomUUID();
        InProcessServerBuilder.forName(nom).addService(faux).build().start();
        return new HotelGrpc(id, "Hotel " + id, InProcessChannelBuilder.forName(nom).build(), "a", "s",
                Duration.ofSeconds(2));
    }

    static ManagedChannel agence(List<HotelGrpc> hotels) throws Exception {
        String nom = "agence-" + UUID.randomUUID();
        InProcessServerBuilder.forName(nom).addService(new ServiceAgenceImpl(hotels)).build().start();
        return InProcessChannelBuilder.forName(nom).build();
    }

    static RechercherOffresRequete recherche() {
        return RechercherOffresRequete.newBuilder().setSejour(SEJOUR).build();
    }

    @Test
    void correlationEtDeadlinePropageesJusquALHotel() throws Exception {
        var id = new AtomicReference<String>();
        var resteMs = new AtomicLong();
        var temoin = new ServerInterceptor() {
            @Override
            public <Q, R> ServerCall.Listener<Q> interceptCall(ServerCall<Q, R> appel, Metadata entetes,
                                                                 ServerCallHandler<Q, R> suite) {
                id.set(entetes.get(Metadata.Key.of("correlation-id", Metadata.ASCII_STRING_MARSHALLER)));
                resteMs.set(Context.current().getDeadline().timeRemaining(TimeUnit.MILLISECONDS));
                return suite.startCall(appel, entetes);
            }
        };
        String nomHotel = "hotel-" + UUID.randomUUID();
        InProcessServerBuilder.forName(nomHotel)
                .addService(ServerInterceptors.intercept(new FauxHotel(0, null, true), temoin)).build().start();
        var hotel = new HotelGrpc("peyrou", "Hotel Peyrou", InProcessChannelBuilder.forName(nomHotel).build(),
                "a", "s", Duration.ofSeconds(2));
        String nom = "agence-" + UUID.randomUUID();
        InProcessServerBuilder.forName(nom).addService(ServerInterceptors.intercept(
                new ServiceAgenceImpl(List.of(hotel)), new Correlation())).build().start();

        var entetes = new Metadata();
        entetes.put(Metadata.Key.of("correlation-id", Metadata.ASCII_STRING_MARSHALLER), "essai-42");
        ServiceAgenceGrpc.newBlockingStub(InProcessChannelBuilder.forName(nom).build())
                .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(entetes))
                .withDeadlineAfter(1, TimeUnit.SECONDS)
                .rechercherOffres(recherche()).forEachRemaining(e -> {});

        assertEquals("essai-42", id.get());
        // l'agence accorde 2 s à l'hôtel, mais l'appelant n'en laisse qu'une : la plus proche l'emporte
        assertTrue(resteMs.get() > 0 && resteMs.get() <= 1000, "reste " + resteMs.get() + " ms");
    }

    @Test
    void identifiantDOffre() {
        var id = IdentifiantOffre.lire("peyrou:1");
        assertEquals("peyrou", id.hotelId());
        assertEquals("1", id.offreId());
        assertEquals("peyrou:1", id.toString());
        assertThrows(IllegalArgumentException.class, () -> IdentifiantOffre.lire("1"));
        assertThrows(IllegalArgumentException.class, () -> IdentifiantOffre.lire(":1"));
    }

    @Test
    void leLentArriveEnDernierEtLesEchecsSontAnnonces() throws Exception {
        var canal = agence(List.of(
                hotel("lent", new FauxHotel(600, null, true)),
                hotel("rapide", new FauxHotel(0, null, true)),
                hotel("panne", new FauxHotel(0, Status.UNAVAILABLE, true))));

        var evenements = new ArrayList<EvenementRecherche>();
        ServiceAgenceGrpc.newBlockingStub(canal).rechercherOffres(recherche()).forEachRemaining(evenements::add);

        var offres = evenements.stream().filter(EvenementRecherche::hasOffre).map(e -> e.getOffre().getId()).toList();
        assertEquals(List.of("rapide:1", "lent:1"), offres);
        var echecs = evenements.stream().filter(EvenementRecherche::hasEchec).map(EvenementRecherche::getEchec).toList();
        assertEquals(1, echecs.size());
        assertEquals("Hotel panne", echecs.get(0).getHotel());
        assertTrue(echecs.get(0).getPanne());
    }

    @Test
    void annulerCoteComparateurArreteLesAppelsAuxHotels() throws Exception {
        var lent = new FauxHotel(500, null, true);
        var canal = agence(List.of(hotel("rapide", new FauxHotel(0, null, true)), hotel("lent", lent)));

        var contexte = Context.current().withCancellation();
        var premier = new CountDownLatch(1);
        contexte.run(() -> ServiceAgenceGrpc.newStub(canal).rechercherOffres(recherche(), new StreamObserver<>() {
            public void onNext(EvenementRecherche e) {
                premier.countDown();
            }

            public void onError(Throwable t) {
            }

            public void onCompleted() {
            }
        }));
        assertTrue(premier.await(2, TimeUnit.SECONDS));
        contexte.cancel(null);

        assertTrue(lent.fini.await(2, TimeUnit.SECONDS));
        assertTrue(lent.annulationVue.get());
    }

    @Test
    void reservationTransmiseAvecLaMemeCle() throws Exception {
        var canal = agence(List.of(hotel("peyrou", new FauxHotel(0, null, true))));
        var stub = ServiceAgenceGrpc.newBlockingStub(canal);
        var demande = ReserverRequete.newBuilder().setCleIdempotence("cle-comparateur").setOffreId("peyrou:1")
                .setSejour(SEJOUR).setClient(Personne.newBuilder().setNom("Lovelace").setPrenom("Ada")).build();

        var premiere = stub.reserver(demande);
        var rejeu = stub.reserver(demande);

        assertEquals(List.of("cle-comparateur", "cle-comparateur"), CLES_RECUES);
        assertFalse(premiere.getDejaTraitee());
        assertTrue(rejeu.getDejaTraitee());
        assertEquals("peyrou:1", rejeu.getReservation().getOffreId());
    }

    @Test
    void offreMalFormeeOuHotelInconnu() throws Exception {
        var stub = ServiceAgenceGrpc.newBlockingStub(agence(List.of(hotel("peyrou", new FauxHotel(0, null, true)))));
        var sansHotel = ReserverRequete.newBuilder().setCleIdempotence("k").setOffreId("1").setSejour(SEJOUR).build();
        var hotelInconnu = sansHotel.toBuilder().setOffreId("ritz:1").build();
        assertEquals(Status.Code.INVALID_ARGUMENT,
                assertThrows(StatusRuntimeException.class, () -> stub.reserver(sansHotel)).getStatus().getCode());
        assertEquals(Status.Code.NOT_FOUND,
                assertThrows(StatusRuntimeException.class, () -> stub.reserver(hotelInconnu)).getStatus().getCode());
    }
}
