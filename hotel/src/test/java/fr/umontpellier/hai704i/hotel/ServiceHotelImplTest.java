package fr.umontpellier.hai704i.hotel;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.contrats.hotel.v1.*;
import io.grpc.*;
import io.grpc.inprocess.*;
import io.grpc.stub.MetadataUtils;
import java.nio.file.Path;
import java.sql.SQLTransientConnectionException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.*;
import org.springframework.grpc.server.exception.GrpcExceptionHandlerInterceptor;

class ServiceHotelImplTest {
    static final Path DONNEES = Path.of("../donnees-hotels");
    static Server serveur;
    static ManagedChannel canal;
    /** agence1 : tarif 100 % (prix = prix de base, les tests A2 restent valables) */
    static ServiceHotelGrpc.ServiceHotelBlockingStub hotel;
    /** agence2 : tarif 90 % */
    static ServiceHotelGrpc.ServiceHotelBlockingStub agence2;
    /** lecture : peut chercher, pas réserver */
    static ServiceHotelGrpc.ServiceHotelBlockingStub lecture;
    static ServiceHotelGrpc.ServiceHotelBlockingStub anonyme;
    static ServiceHotelGrpc.ServiceHotelBlockingStub mauvaisSecret;
    static ServiceHotelGrpc.ServiceHotelBlockingStub hotelier;

    /** Des réservations en mémoire : le test ne dépend pas de JPA. */
    static class ReservationsMemoire implements Reservations {
        final List<Reservation> liste = new ArrayList<>();

        public Optional<Reservation> parCle(String agence, String cle) {
            return liste.stream().filter(r -> r.agence().equals(agence) && r.cleIdempotence().equals(cle)).findFirst();
        }

        public boolean chambrePrise(String offreId, LocalDate a, LocalDate d) {
            return liste.stream().anyMatch(r -> r.offreId().equals(offreId) && r.arrivee().isBefore(d) && r.depart().isAfter(a));
        }

        public Reservation enregistrer(Reservation r) {
            if (r.cleIdempotence().equals("base-arretee")) {
                throw new IllegalStateException(new SQLTransientConnectionException("base arrêtée"));
            }
            if (r.cleIdempotence().equals("bogue")) {
                throw new IllegalStateException("bogue");
            }
            liste.add(r);
            return r;
        }
    }

    static final ReservationsMemoire RESERVATIONS = new ReservationsMemoire();

    @BeforeAll
    static void demarrer() throws Exception {
        var config = new HotelConfig("Test", 4, "France", "Montpellier", "Rue", "1", DONNEES.resolve("peyrou.csv"), DONNEES.resolve("photos"), true);
        var partenaires = new Partenaires(Map.of(
                "agence1", new Partenaires.Partenaire("s1", 100, true),
                "agence2", new Partenaires.Partenaire("s2", 90, true),
                "lecture", new Partenaires.Partenaire("s3", 100, false),
                "hotelier", new Partenaires.Partenaire("s4", 100, false)));
        var service = new ServiceHotelImpl(config, new Catalogue(config), RESERVATIONS);
        serveur = InProcessServerBuilder.forName("t").directExecutor()
                .addService(ServerInterceptors.intercept(service,
                        new GrpcExceptionHandlerInterceptor(new ErreursImprevues()), new IdentiteAgence(partenaires)))
                .build().start();
        canal = InProcessChannelBuilder.forName("t").directExecutor().build();
        anonyme = ServiceHotelGrpc.newBlockingStub(canal);
        hotel = en("agence1", "s1");
        agence2 = en("agence2", "s2");
        lecture = en("lecture", "s3");
        mauvaisSecret = en("agence1", "faux");
        hotelier = en("hotelier", "s4");
    }

    /** Un stub qui envoie agence-id et agence-secret en métadonnées à chaque appel. */
    static ServiceHotelGrpc.ServiceHotelBlockingStub en(String id, String secret) {
        var md = new Metadata();
        md.put(IdentiteAgence.AGENCE_ID, id);
        md.put(IdentiteAgence.AGENCE_SECRET, secret);
        return anonyme.withInterceptors(MetadataUtils.newAttachHeadersInterceptor(md));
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

    static ReserverRequete demande(String cle, String offre, int arrivee, int depart) {
        return ReserverRequete.newBuilder().setCleIdempotence(cle).setOffreId(offre)
                .setSejour(sejour(arrivee, depart, 2))
                .setClient(Personne.newBuilder().setNom("Lovelace").setPrenom("Ada")).build();
    }

    // ---------------------------------------------------------------- A2

    @Test
    void rechercheRendOffresAuPrixDuSejour() {
        var rep = hotel.rechercherOffres(RechercherOffresRequete.newBuilder().setSejour(sejour(10, 12, 2)).build());
        assertEquals("Test", rep.getHotel().getNom());
        assertEquals(3, rep.getOffresCount());
        assertEquals(17800, rep.getOffres(0).getPrixSejour().getCentimes());
        assertTrue(rep.getOffres(0).getAnnulationGratuite());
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

    // ---------------------------------------------------------------- A3.1 : qui appelle ?

    @Test
    void agenceAbsenteOuSecretFauxRefusee() {
        var req = RechercherOffresRequete.newBuilder().setSejour(sejour(10, 12, 2)).build();
        assertEquals(Status.Code.UNAUTHENTICATED, code(() -> anonyme.rechercherOffres(req)));
        assertEquals(Status.Code.UNAUTHENTICATED, code(() -> mauvaisSecret.rechercherOffres(req)));
        assertEquals(Status.Code.UNAUTHENTICATED, code(() -> en("inconnue", "s1").rechercherOffres(req)));
    }

    @Test
    void deuxAgencesVoientDeuxPrix() {
        var req = ConsulterOffreRequete.newBuilder().setOffreId("1").setSejour(sejour(10, 11, 2)).build();
        assertEquals(8900, hotel.consulterOffre(req).getOffre().getPrixSejour().getCentimes());
        assertEquals(8010, agence2.consulterOffre(req).getOffre().getPrixSejour().getCentimes());
    }

    @Test
    void agenceEnLectureSeuleNePeutPasReserver() {
        assertEquals(Status.Code.PERMISSION_DENIED, code(() -> lecture.reserver(demande("L-1", "1", 1, 2))));
    }

    // ---------------------------------------------------------------- A3.2 : réserver, rejouer

    @Test
    void rejeuRendLaMemeReservationSansDoublon() {
        var premiere = hotel.reserver(demande("cle-rejeu", "2", 20, 22));
        var rejeu = hotel.reserver(demande("cle-rejeu", "2", 20, 22));
        assertFalse(premiere.getDejaTraitee());
        assertTrue(rejeu.getDejaTraitee());
        assertEquals(premiere.getReservation().getReference(), rejeu.getReservation().getReference());
        assertEquals(1, RESERVATIONS.liste.stream().filter(r -> r.cleIdempotence().equals("cle-rejeu")).count());
    }

    @Test
    void chambrePriseRefuseeEtAbsenteDeLaRecherche() {
        hotel.reserver(demande("cle-a", "4", 24, 27));
        assertEquals(Status.Code.FAILED_PRECONDITION, code(() -> agence2.reserver(demande("cle-b", "4", 26, 28))));
        var offres = hotel.rechercherOffres(RechercherOffresRequete.newBuilder().setSejour(sejour(25, 26, 2)).build());
        assertTrue(offres.getOffresList().stream().noneMatch(o -> o.getId().equals("4")));
    }

    @Test
    void memeCleAutreDemande() {
        hotel.reserver(demande("cle-x", "1", 1, 2));
        assertEquals(Status.Code.ALREADY_EXISTS, code(() -> hotel.reserver(demande("cle-x", "1", 3, 4))));
    }

    @Test
    void demandesMalFormeesEtOffreInconnue() {
        assertEquals(Status.Code.NOT_FOUND, code(() -> hotel.reserver(demande("cle-n", "X", 1, 2))));
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.reserver(demande("cle-d", "1", 5, 4))));
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.reserver(demande("", "1", 1, 2))));
        var tropDeMonde = demande("cle-p", "1", 1, 2).toBuilder().setSejour(sejour(1, 2, 9)).build();
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.reserver(tropDeMonde)));
    }

    @Test
    void nomOuCleTropLongs() {
        var trop = "x".repeat(256);
        var nomTropLong = demande("cle-l", "1", 1, 2).toBuilder()
                .setClient(Personne.newBuilder().setNom(trop).setPrenom("Ada")).build();
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.reserver(nomTropLong)));
        assertEquals(Status.Code.INVALID_ARGUMENT, code(() -> hotel.reserver(demande(trop, "1", 1, 2))));
    }

    @Test
    void exceptionImprevueJamaisUnknown() {
        assertEquals(Status.Code.UNAVAILABLE, code(() -> hotel.reserver(demande("base-arretee", "1", 8, 9))));
        assertEquals(Status.Code.INTERNAL, code(() -> hotel.reserver(demande("bogue", "1", 8, 9))));
    }

    // ---------------------------------------------------------------- B

    static Fermeture fermeture(String offre, int debut, int fin) {
        return Fermeture.newBuilder().setOffreId(offre).setDebut(date(debut)).setFin(date(fin)).build();
    }

    /** Envoie les fermetures, puis la fin d'envoi ; rend le bilan ou l'erreur. */
    static Object envoyer(ServiceHotelGrpc.ServiceHotelStub stub, Fermeture... fermetures) {
        var resultat = new java.util.concurrent.atomic.AtomicReference<Object>();
        var entree = stub.declarerFermetures(new io.grpc.stub.StreamObserver<BilanFermetures>() {
            public void onNext(BilanFermetures b) { resultat.set(b); }
            public void onError(Throwable t) { resultat.set(t); }
            public void onCompleted() {}
        });
        for (var f : fermetures) {
            entree.onNext(f);
        }
        entree.onCompleted();
        return resultat.get();
    }

    @Test
    void fermeturesAppliqueesApresFinDEnvoi() {
        var stub = ServiceHotelGrpc.newStub(canal).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(meta("hotelier", "s4")));
        var bilan = (BilanFermetures) envoyer(stub, fermeture("1", 27, 30), fermeture("2", 27, 30));
        assertEquals(2, bilan.getRecues());
        var offres = hotel.rechercherOffres(RechercherOffresRequete.newBuilder().setSejour(sejour(28, 29, 1)).build());
        assertTrue(offres.getOffresList().stream().noneMatch(o -> o.getId().equals("1") || o.getId().equals("2")));
        assertEquals(Status.Code.FAILED_PRECONDITION, code(() -> hotel.reserver(demande("f1", "1", 28, 29))));
    }

    @Test
    void uneEntreeInvalideAnnuleTout() {
        var stub = ServiceHotelGrpc.newStub(canal).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(meta("hotelier", "s4")));
        var erreur = (StatusRuntimeException) envoyer(stub, fermeture("3", 1, 5), fermeture("inconnue", 1, 5));
        assertEquals(Status.Code.NOT_FOUND, erreur.getStatus().getCode());
        var offres = hotel.rechercherOffres(RechercherOffresRequete.newBuilder().setSejour(sejour(2, 4, 1)).build());
        assertTrue(offres.getOffresList().stream().anyMatch(o -> o.getId().equals("3")));
    }

    @Test
    void fermeturesReserveesALHotelier() {
        var stub = ServiceHotelGrpc.newStub(canal).withInterceptors(MetadataUtils.newAttachHeadersInterceptor(meta("agence1", "s1")));
        var erreur = (StatusRuntimeException) envoyer(stub, fermeture("1", 1, 5));
        assertEquals(Status.Code.PERMISSION_DENIED, erreur.getStatus().getCode());
    }

    static Metadata meta(String id, String secret) {
        var md = new Metadata();
        md.put(IdentiteAgence.AGENCE_ID, id);
        md.put(IdentiteAgence.AGENCE_SECRET, secret);
        return md;
    }
}
