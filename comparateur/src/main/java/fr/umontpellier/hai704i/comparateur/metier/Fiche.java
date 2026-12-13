package fr.umontpellier.hai704i.comparateur.metier;

public record Fiche(String hotel, String ville, int categorie, String typeChambre, int nbLits,
                    long prixCentimes, boolean aUnePhoto) {}
