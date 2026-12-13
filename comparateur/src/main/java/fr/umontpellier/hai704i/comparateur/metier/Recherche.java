package fr.umontpellier.hai704i.comparateur.metier;

import java.time.LocalDate;

public record Recherche(LocalDate arrivee, LocalDate depart, int personnes) {
    public Recherche {
        if (arrivee == null || depart == null || !depart.isAfter(arrivee)) {
            throw new IllegalArgumentException("le départ doit suivre l'arrivée");
        }
        if (personnes <= 0) {
            throw new IllegalArgumentException("au moins une personne");
        }
    }
}
