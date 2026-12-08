package fr.umontpellier.hai704i.agence.metier;

import java.util.concurrent.CompletableFuture;

public interface Hotel {
    CompletableFuture<ReponseHotel> rechercher(Recherche recherche);
}
