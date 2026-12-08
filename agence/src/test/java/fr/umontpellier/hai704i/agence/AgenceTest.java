package fr.umontpellier.hai704i.agence;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.agence.grpc.HotelGrpc;
import fr.umontpellier.hai704i.agence.metier.*;
import fr.umontpellier.hai704i.agence.metier.Echec.Cause;
import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import fr.umontpellier.hai704i.contrats.hotel.v1.Offre;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class AgenceTest {
    static final Recherche RECHERCHE = new Recherche(LocalDate.of(2027, 4, 10), LocalDate.of(2027, 4, 12), 2);

    static HotelGrpc hotel(String nom, Consumer<StreamObserver<RechercherOffresReponse>> comportement) throws Exception {
        InProcessServerBuilder.forName(nom).addService(new ServiceHotelGrpc.ServiceHotelImplBase() {
            @Override
            public void rechercherOffres(RechercherOffresRequete req, StreamObserver<RechercherOffresReponse> out) {
                comportement.accept(out);
            }
        }).build().start();
        return client(nom);
    }

    static HotelGrpc client(String nom) {
        return new HotelGrpc(nom, InProcessChannelBuilder.forName(nom).build(), "a", "s", Duration.ofMillis(500));
    }

    @Test
    void resultatPartielEtEchecsNommes() throws Exception {
        var debout = hotel("debout", out -> {
            out.onNext(RechercherOffresReponse.newBuilder().addOffres(Offre.newBuilder().setId("1")).build());
            out.onCompleted();
        });
        var lent = hotel("lent", out -> { });
        var refus = hotel("refus", out -> out.onError(Status.UNAUTHENTICATED.asRuntimeException()));
        var bogue = hotel("bogue", out -> out.onError(Status.UNKNOWN.asRuntimeException()));
        var arrete = client("personne-n-ecoute");

        var reponses = new Agence(List.of(debout, lent, refus, bogue, arrete)).rechercher(RECHERCHE);

        assertEquals(1, reponses.get(0).offres().size());
        assertNull(reponses.get(0).echec());
        assertEquals(List.of(Cause.TROP_LENT, Cause.ACCES_REFUSE, Cause.PANNE_HOTEL, Cause.INJOIGNABLE),
                reponses.stream().skip(1).map(r -> r.echec().cause()).toList());
    }
}
