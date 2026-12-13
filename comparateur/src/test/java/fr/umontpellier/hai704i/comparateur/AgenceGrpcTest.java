package fr.umontpellier.hai704i.comparateur;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.comparateur.grpc.AgenceGrpc;
import fr.umontpellier.hai704i.comparateur.metier.*;
import fr.umontpellier.hai704i.contrats.agence.v1.*;
import fr.umontpellier.hai704i.contrats.hotel.v1.Montant;
import fr.umontpellier.hai704i.contrats.hotel.v1.Reservation;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AgenceGrpcTest {
    static final Recherche SEJOUR = new Recherche(LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 12), 2);

    static class FausseAgence extends ServiceAgenceGrpc.ServiceAgenceImplBase {
        final List<String> cles = new ArrayList<>();

        @Override
        public void rechercherOffres(RechercherOffresRequete req, StreamObserver<EvenementRecherche> out) {
            out.onNext(EvenementRecherche.newBuilder().setOffre(OffreAgence.newBuilder().setId("peyrou:1")
                    .setHotel("Hotel Peyrou").setTypeChambre("double").setNbLits(2)
                    .setPrixSejour(Montant.newBuilder().setCentimes(16020).setDevise("EUR"))).build());
            out.onNext(EvenementRecherche.newBuilder().setEchec(EchecHotel.newBuilder().setHotel("Hotel Comedie")
                    .setPanne(true).setRaison("injoignable")).build());
            out.onCompleted();
        }

        @Override
        public void reserver(ReserverRequete req, StreamObserver<ReserverReponse> out) {
            if (req.getOffreId().equals("peyrou:9")) {
                out.onError(Status.NOT_FOUND.withDescription("offre inconnue").asRuntimeException());
                return;
            }
            if (req.getOffreId().equals("peyrou:8")) {
                out.onError(Status.UNAVAILABLE.withDescription("hôtel injoignable").asRuntimeException());
                return;
            }
            cles.add(req.getCleIdempotence());
            out.onNext(ReserverReponse.newBuilder().setHotel("Hotel Peyrou")
                    .setReservation(Reservation.newBuilder().setReference("R-42")
                            .setPrix(Montant.newBuilder().setCentimes(16020).setDevise("EUR")))
                    .build());
            out.onCompleted();
        }
    }

    static AgenceGrpc agence(FausseAgence service) throws Exception {
        String nom = "agence-" + UUID.randomUUID();
        InProcessServerBuilder.forName(nom).directExecutor().addService(service).build().start();
        return new AgenceGrpc("agence1", InProcessChannelBuilder.forName(nom).directExecutor().build(),
                Duration.ofSeconds(2));
    }

    @Test
    void leFluxDevientOffresEtEchecsDuMetier() throws Exception {
        var offres = new ArrayList<OffreComparee>();
        var echecs = new ArrayList<EchecRecherche>();
        agence(new FausseAgence()).rechercher(SEJOUR, new Ecouteur() {
            public void offre(OffreComparee o) {
                offres.add(o);
            }

            public void echec(EchecRecherche e) {
                echecs.add(e);
            }
        }).join();

        assertEquals(1, offres.size());
        assertEquals("agence1", offres.get(0).agence());
        assertEquals("peyrou:1", offres.get(0).id());
        assertEquals(16020, offres.get(0).prixCentimes());
        assertEquals("Hotel Comedie", echecs.get(0).hotel());
        assertTrue(echecs.get(0).panne());
    }

    @Test
    void reservationEtTraductionDesStatuts() throws Exception {
        var service = new FausseAgence();
        var agence = agence(service);
        var demande = DemandeReservation.nouvelle("peyrou:1", SEJOUR, new Client("Lovelace", "Ada"));

        var confirmation = agence.reserver(demande);
        assertEquals("R-42", confirmation.reference());
        assertEquals(List.of(demande.cleIdempotence()), service.cles);

        var inconnue = DemandeReservation.nouvelle("peyrou:9", SEJOUR, new Client("Lovelace", "Ada"));
        assertThrows(RefusAgence.class, () -> agence.reserver(inconnue));
        var injoignable = DemandeReservation.nouvelle("peyrou:8", SEJOUR, new Client("Lovelace", "Ada"));
        assertThrows(AgenceIndisponible.class, () -> agence.reserver(injoignable));
    }

    @Test
    void agenceArreteeDevientIndisponible() {
        var absente = new AgenceGrpc("agence2", InProcessChannelBuilder.forName("personne-" + UUID.randomUUID()).build(),
                Duration.ofSeconds(1));
        var erreur = assertThrows(java.util.concurrent.CompletionException.class,
                () -> absente.rechercher(SEJOUR, new Ecouteur() {
                    public void offre(OffreComparee o) {
                    }

                    public void echec(EchecRecherche e) {
                    }
                }).join());
        assertInstanceOf(AgenceIndisponible.class, erreur.getCause());
    }
}
