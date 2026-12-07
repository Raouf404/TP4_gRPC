package fr.umontpellier.hai704i.hotel;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import io.grpc.*;
import io.grpc.inprocess.*;
import java.nio.file.Path;
import org.junit.jupiter.api.*;

class ServiceHotelImplTest {
    static final Path DONNEES = Path.of("../donnees-hotels");
    static Server serveur;
    static ManagedChannel canal;
    static ServiceHotelGrpc.ServiceHotelBlockingStub hotel;

    @BeforeAll
    static void demarrer() throws Exception {
        var config = new HotelConfig("Test", 4, "France", "Montpellier", "Rue", "1", DONNEES.resolve("peyrou.csv"), DONNEES.resolve("photos"));
        serveur = InProcessServerBuilder.forName("t").directExecutor()
                .addService(new ServiceHotelImpl(config, new Catalogue(config))).build().start();
        canal = InProcessChannelBuilder.forName("t").directExecutor().build();
        hotel = ServiceHotelGrpc.newBlockingStub(canal);
    }

    @AfterAll
    static void arreter() {
        canal.shutdownNow();
        serveur.shutdownNow();
    }

    static Date date(int j) {
        return Date.newBuilder().setAnnee(2027).setMois(3).setJour(j).build();
    }

    static Sejour sejour(int arrivee, int depart, int personnes) {
        return Sejour.newBuilder().setArrivee(date(arrivee)).setDepart(date(depart)).setNbPersonnes(personnes).build();
    }

    static Status.Code code(Runnable appel) {
        return assertThrows(StatusRuntimeException.class, appel::run).getStatus().getCode();
    }

    @Test
    void rechercheRendOffresAuPrixDuSejour() {
        var rep = hotel.rechercherOffres(RechercherOffresRequete.newBuilder().setSejour(sejour(10, 12, 2)).build());
        assertEquals("Test", rep.getHotel().getNom());
        assertEquals(3, rep.getOffresCount());
        assertEquals(17800, rep.getOffres(0).getPrixSejour().getCentimes());
    }

    @Test
    void plafondATraiteCommeUnPlafondEtRienNeSortSansResultat() {
        var req = RechercherOffresRequete.newBuilder().setSejour(sejour(10, 12, 2))
                .setPrixMax(Montant.newBuilder().setCentimes(1).setDevise("EUR")).build();
        assertEquals(0, hotel.rechercherOffres(req).getOffresCount());
    }

    @Test
    void sejourInvalide() {
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.rechercherOffres(
                RechercherOffresRequete.newBuilder().setSejour(sejour(12, 10, 2)).build())));
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.rechercherOffres(RechercherOffresRequete.getDefaultInstance())));
    }

    @Test
    void consulterOffre() {
        var rep = hotel.consulterOffre(ConsulterOffreRequete.newBuilder().setOffreId("1").setSejour(sejour(10, 11, 2)).build());
        assertEquals(8900, rep.getOffre().getPrixSejour().getCentimes());
        assertEquals(Status.Code.NOT_FOUND, code(() -> hotel.consulterOffre(
                ConsulterOffreRequete.newBuilder().setOffreId("X").setSejour(sejour(10, 11, 2)).build())));
    }

    @Test
    void photoTypee() {
        var photo = hotel.obtenirPhoto(ObtenirPhotoRequete.newBuilder().setOffreId("1").build()).getPhoto();
        assertEquals("image/jpeg", photo.getTypeMedia());
        assertTrue(photo.getContenu().size() > 0);
        assertEquals(Status.Code.NOT_FOUND, code(() -> hotel.obtenirPhoto(ObtenirPhotoRequete.newBuilder().setOffreId("4").build())));
    }
}
