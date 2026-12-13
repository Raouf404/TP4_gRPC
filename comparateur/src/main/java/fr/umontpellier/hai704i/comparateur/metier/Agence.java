package fr.umontpellier.hai704i.comparateur.metier;

import java.util.concurrent.CompletableFuture;

public interface Agence {
    String nom();

    CompletableFuture<Void> rechercher(Recherche recherche, Ecouteur ecouteur);

    Fiche consulter(String offreId, Recherche recherche);

    Photo photo(String offreId);

    Confirmation reserver(DemandeReservation demande);
}
