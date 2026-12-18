package fr.umontpellier.hai704i.comparateur.metier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import java.util.stream.Collectors;

public class Comparateur {
    private final Map<String, Agence> agences;

    public Comparateur(List<? extends Agence> agences) {
        this.agences = agences.stream().collect(Collectors.toMap(Agence::nom, Function.identity(),
                (a, b) -> a, java.util.LinkedHashMap::new));
    }

    public Resultat rechercher(Recherche recherche, Ecouteur affichage) {
        Correlation.nouvelle();
        var offres = Collections.synchronizedList(new ArrayList<OffreComparee>());
        var echecs = Collections.synchronizedList(new ArrayList<EchecRecherche>());
        var collecte = new Ecouteur() {
            @Override
            public void offre(OffreComparee offre) {
                offres.add(offre);
                affichage.offre(offre);
            }

            @Override
            public void echec(EchecRecherche echec) {
                echecs.add(echec);
                affichage.echec(echec);
            }
        };
        var appels = agences.values().stream()
                .map(a -> lancer(a, recherche, collecte)
                        .exceptionally(t -> {
                            collecte.echec(new EchecRecherche(a.nom(), null, true, message(t)));
                            return null;
                        }))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(appels).join();
        var classement = offres.stream()
                .sorted(Comparator.comparingLong(OffreComparee::prixCentimes).thenComparing(OffreComparee::agence))
                .toList();
        return new Resultat(classement, List.copyOf(echecs));
    }

    private static CompletableFuture<Void> lancer(Agence a, Recherche r, Ecouteur e) {
        try {
            return a.rechercher(r, e);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    public Fiche consulter(OffreComparee offre, Recherche recherche) {
        Correlation.nouvelle();
        return agence(offre).consulter(offre.id(), recherche);
    }

    public Photo photo(OffreComparee offre) {
        Correlation.nouvelle();
        return agence(offre).photo(offre.id());
    }

    public Confirmation reserver(OffreComparee offre, Recherche sejour, Client client) {
        Correlation.nouvelle(); // le second essai garde le même identifiant
        var demande = DemandeReservation.nouvelle(offre.id(), sejour, client);
        var agence = agence(offre);
        try {
            return agence.reserver(demande);
        } catch (AgenceIndisponible premiereFois) {
            return agence.reserver(demande);
        }
    }

    private Agence agence(OffreComparee offre) {
        var agence = agences.get(offre.agence());
        if (agence == null) {
            throw new RefusAgence("agence inconnue : " + offre.agence());
        }
        return agence;
    }

    private static String message(Throwable t) {
        var cause = t instanceof CompletionException && t.getCause() != null ? t.getCause() : t;
        return cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
    }
}
