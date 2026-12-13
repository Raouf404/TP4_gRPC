package fr.umontpellier.hai704i.comparateur.metier;

public record EchecRecherche(String agence, String hotel, boolean panne, String raison) {
    public boolean agenceEntiere() {
        return hotel == null;
    }
}
