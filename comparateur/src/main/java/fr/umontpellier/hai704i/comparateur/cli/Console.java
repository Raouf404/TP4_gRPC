package fr.umontpellier.hai704i.comparateur.cli;

import fr.umontpellier.hai704i.comparateur.metier.*;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

public class Console {
    private final Comparateur comparateur;
    private final BufferedReader entree;
    private final PrintStream sortie;
    private Recherche derniereRecherche;
    private List<OffreComparee> derniersResultats = List.of();

    public Console(Comparateur comparateur, BufferedReader entree, PrintStream sortie) {
        this.comparateur = comparateur;
        this.entree = entree;
        this.sortie = sortie;
    }

    public void lancer() throws IOException {
        while (true) {
            sortie.println();
            sortie.println("1. Chercher des offres");
            sortie.println("2. Consulter une offre");
            sortie.println("3. Enregistrer la photo d'une offre");
            sortie.println("4. Réserver une offre");
            sortie.println("0. Quitter");
            String choix = lire("Choix");
            if (choix == null || choix.equals("0")) {
                return;
            }
            try {
                switch (choix) {
                    case "1" -> chercher();
                    case "2" -> consulter();
                    case "3" -> photo();
                    case "4" -> reserver();
                    default -> sortie.println("Choix inconnu.");
                }
            } catch (RefusAgence | AgenceIndisponible | AgenceEnPanne | IllegalArgumentException e) {
                sortie.println("Impossible : " + e.getMessage());
            }
        }
    }

    private void chercher() throws IOException {
        var arrivee = date("Arrivée (AAAA-MM-JJ)");
        var depart = date("Départ (AAAA-MM-JJ)");
        int personnes = entier("Nombre de personnes");
        derniereRecherche = new Recherche(arrivee, depart, personnes);

        sortie.println();
        sortie.println("Au fil des réponses :");
        long debut = System.nanoTime();
        var resultat = comparateur.rechercher(derniereRecherche, new Ecouteur() {
            @Override
            public synchronized void offre(OffreComparee o) {
                sortie.printf("  [%5d ms] %-8s %-12s %-20s %s%n", ecoule(debut), o.agence(), o.id(), o.typeChambre(),
                        euros(o.prixCentimes()));
            }

            @Override
            public synchronized void echec(EchecRecherche e) {
                String qui = e.agenceEntiere() ? "agence " + e.agence() : e.hotel() + " (via " + e.agence() + ")";
                sortie.printf("  [%5d ms] %s %s : %s%n", ecoule(debut), e.panne() ? "PANNE" : "REFUS", qui, e.raison());
            }
        });

        derniersResultats = resultat.classement();
        sortie.println();
        sortie.println("Classement par prix :");
        if (derniersResultats.isEmpty()) {
            sortie.println("  aucune offre");
        }
        for (int i = 0; i < derniersResultats.size(); i++) {
            var o = derniersResultats.get(i);
            sortie.printf("  %2d. %-11s %-8s %-16s %-20s %d lit(s)%s%n", i + 1, euros(o.prixCentimes()), o.agence(),
                    o.hotel(), o.typeChambre(), o.nbLits(), o.aUnePhoto() ? ", photo" : "");
        }
        if (!resultat.echecs().isEmpty()) {
            sortie.println("Sans réponse : " + resultat.echecs().size() + " (voir ci-dessus)");
        }
    }

    private void consulter() throws IOException {
        var offre = choisir();
        var f = comparateur.consulter(offre, derniereRecherche);
        sortie.printf("%s, %s (%d étoiles)%n%s, %d lit(s), %s pour le séjour%s%n", f.hotel(), f.ville(), f.categorie(),
                f.typeChambre(), f.nbLits(), euros(f.prixCentimes()), f.aUnePhoto() ? ", photo disponible" : "");
    }

    private void photo() throws IOException {
        var offre = choisir();
        var p = comparateur.photo(offre);
        var fichier = Path.of("photo-" + offre.id().replace(':', '-') + "." + p.extension());
        Files.write(fichier, p.contenu());
        sortie.println("Photo enregistrée : " + fichier.toAbsolutePath() + " (" + p.contenu().length + " octets)");
    }

    private void reserver() throws IOException {
        var offre = choisir();
        var client = new Client(lire("Nom"), lire("Prénom"));
        var c = comparateur.reserver(offre, derniereRecherche, client);
        sortie.printf("Réservation %s : %s, %s, %s%n", c.dejaTraitee() ? "déjà enregistrée" : "confirmée",
                c.reference(), c.hotel(), euros(c.prixCentimes()));
    }

    private OffreComparee choisir() throws IOException {
        if (derniersResultats.isEmpty()) {
            throw new IllegalArgumentException("faites d'abord une recherche (choix 1)");
        }
        int n = entier("Numéro de l'offre dans le classement");
        if (n < 1 || n > derniersResultats.size()) {
            throw new IllegalArgumentException("numéro entre 1 et " + derniersResultats.size());
        }
        return derniersResultats.get(n - 1);
    }

    private String lire(String question) throws IOException {
        sortie.print(question + " : ");
        sortie.flush();
        String ligne = entree.readLine();
        return ligne == null ? null : ligne.strip();
    }

    private LocalDate date(String question) throws IOException {
        try {
            return LocalDate.parse(lire(question));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException("date attendue au format AAAA-MM-JJ");
        }
    }

    private int entier(String question) throws IOException {
        try {
            return Integer.parseInt(lire(question));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("nombre entier attendu");
        }
    }

    private static long ecoule(long debut) {
        return (System.nanoTime() - debut) / 1_000_000;
    }

    static String euros(long centimes) {
        return String.format(Locale.FRANCE, "%,.2f €", centimes / 100.0);
    }
}
