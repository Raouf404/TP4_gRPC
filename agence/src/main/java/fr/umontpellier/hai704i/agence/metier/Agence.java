package fr.umontpellier.hai704i.agence.metier;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public class Agence {
    private final List<? extends Hotel> hotels;

    public Agence(List<? extends Hotel> hotels) {
        this.hotels = hotels;
    }

    public List<ReponseHotel> rechercher(Recherche recherche) {
        var appels = hotels.stream().map(h -> h.rechercher(recherche)).toList();
        return appels.stream().map(CompletableFuture::join).toList();
    }

    public CompletableFuture<Void> rechercherAuFilDeLeau(Recherche recherche, Consumer<ReponseHotel> chaqueReponse) {
        var appels = hotels.stream()
                .map(h -> h.rechercher(recherche).thenAccept(chaqueReponse))
                .toArray(CompletableFuture[]::new);
        return CompletableFuture.allOf(appels);
    }
}
