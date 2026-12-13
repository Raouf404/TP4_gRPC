package fr.umontpellier.hai704i.comparateur;

import static org.junit.jupiter.api.Assertions.*;

import fr.umontpellier.hai704i.comparateur.metier.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class ComparateurTest {
    static final Recherche SEJOUR = new Recherche(LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 12), 2);

    static class FausseAgence implements Agence {
        final String nom;
        final List<OffreComparee> offres;
        final long attenteMs;
        final RuntimeException panne;
        final List<String> clesRecues = Collections.synchronizedList(new ArrayList<>());
        int indisponibleEncore;

        FausseAgence(String nom, long attenteMs, RuntimeException panne, long... prix) {
            this.nom = nom;
            this.attenteMs = attenteMs;
            this.panne = panne;
            var liste = new ArrayList<OffreComparee>();
            for (int i = 0; i < prix.length; i++) {
                liste.add(new OffreComparee(nom, "peyrou:" + (i + 1), "Hotel Peyrou", "double", 2, prix[i], true));
            }
            this.offres = liste;
        }

        public String nom() {
            return nom;
        }

        public CompletableFuture<Void> rechercher(Recherche r, Ecouteur e) {
            if (panne != null) {
                return CompletableFuture.failedFuture(panne);
            }
            return CompletableFuture.runAsync(() -> {
                try {
                    Thread.sleep(attenteMs);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                offres.forEach(e::offre);
            });
        }

        public Fiche consulter(String offreId, Recherche r) {
            return new Fiche("Hotel Peyrou", "Montpellier", 4, "double", 2, 1000, true);
        }

        public Photo photo(String offreId) {
            return new Photo(new byte[] {1, 2, 3}, "image/jpeg");
        }

        public Confirmation reserver(DemandeReservation d) {
            boolean rejeu = clesRecues.contains(d.cleIdempotence());
            clesRecues.add(d.cleIdempotence());
            if (indisponibleEncore > 0) {
                indisponibleEncore--;
                throw new AgenceIndisponible(nom + " trop lente");
            }
            return new Confirmation("R-1", "Hotel Peyrou", 16020, rejeu);
        }
    }

    static class Journal implements Ecouteur {
        final List<String> evenements = Collections.synchronizedList(new ArrayList<>());

        public void offre(OffreComparee o) {
            evenements.add(o.agence() + " " + o.id());
        }

        public void echec(EchecRecherche e) {
            evenements.add("echec " + e.agence());
        }
    }

    @Test
    void classementParPrixEtMemeChambreADeuxPrix() {
        var agence1 = new FausseAgence("agence1", 0, null, 16020, 26100);
        var agence2 = new FausseAgence("agence2", 0, null, 16910, 27550);
        var resultat = new Comparateur(List.of(agence1, agence2)).rechercher(SEJOUR, new Journal());

        assertEquals(List.of(16020L, 16910L, 26100L, 27550L),
                resultat.classement().stream().map(OffreComparee::prixCentimes).toList());
        var memeChambre = resultat.classement().stream().filter(o -> o.id().equals("peyrou:1")).toList();
        assertEquals(2, memeChambre.size());
        assertNotEquals(memeChambre.get(0).prixCentimes(), memeChambre.get(1).prixCentimes());
    }

    @Test
    void lesOffresSAffichentAvantLaFinDeLaPlusLente() {
        var rapide = new FausseAgence("rapide", 0, null, 100);
        var lente = new FausseAgence("lente", 400, null, 50);
        var journal = new Journal();
        var resultat = new Comparateur(List.of(lente, rapide)).rechercher(SEJOUR, journal);

        assertEquals(List.of("rapide peyrou:1", "lente peyrou:1"), journal.evenements);
        assertEquals("lente", resultat.classement().get(0).agence());
    }

    @Test
    void uneAgenceAbsenteNEmpechePasLeReste() {
        var presente = new FausseAgence("agence1", 0, null, 16020);
        var absente = new FausseAgence("agence2", 0, new AgenceIndisponible("agence2 injoignable"));
        var resultat = new Comparateur(List.of(presente, absente)).rechercher(SEJOUR, new Journal());

        assertEquals(1, resultat.classement().size());
        assertEquals(1, resultat.echecs().size());
        assertTrue(resultat.echecs().get(0).agenceEntiere());
        assertEquals("agence2", resultat.echecs().get(0).agence());
    }

    @Test
    void reservationReessayeeUneFoisAvecLaMemeCle() {
        var agence = new FausseAgence("agence1", 0, null, 16020);
        agence.indisponibleEncore = 1;
        var comparateur = new Comparateur(List.of(agence));
        var offre = comparateur.rechercher(SEJOUR, new Journal()).classement().get(0);

        var confirmation = comparateur.reserver(offre, SEJOUR, new Client("Lovelace", "Ada"));

        assertEquals(2, agence.clesRecues.size());
        assertEquals(agence.clesRecues.get(0), agence.clesRecues.get(1));
        assertTrue(confirmation.dejaTraitee());
    }

    @Test
    void unRefusNEstPasReessaye() {
        var agence = new FausseAgence("agence1", 0, null, 16020) {
            @Override
            public Confirmation reserver(DemandeReservation d) {
                clesRecues.add(d.cleIdempotence());
                throw new RefusAgence("chambre déjà réservée");
            }
        };
        var comparateur = new Comparateur(List.of(agence));
        var offre = comparateur.rechercher(SEJOUR, new Journal()).classement().get(0);

        assertThrows(RefusAgence.class, () -> comparateur.reserver(offre, SEJOUR, new Client("Lovelace", "Ada")));
        assertEquals(1, agence.clesRecues.size());
    }

    @Test
    void sejourInvalideRefuseSansReseau() {
        assertThrows(IllegalArgumentException.class,
                () -> new Recherche(LocalDate.of(2027, 5, 12), LocalDate.of(2027, 5, 10), 2));
        assertThrows(IllegalArgumentException.class,
                () -> new Recherche(LocalDate.of(2027, 5, 10), LocalDate.of(2027, 5, 12), 0));
    }
}
