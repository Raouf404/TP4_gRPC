package fr.umontpellier.hai704i.comparateur.metier;

public record OffreComparee(String agence, String id, String hotel, String typeChambre, int nbLits,
                            long prixCentimes, boolean aUnePhoto) {}
