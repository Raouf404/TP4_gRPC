package fr.umontpellier.hai704i.agence.metier;

import java.time.LocalDate;

public record Recherche(LocalDate arrivee, LocalDate depart, int personnes) {}
