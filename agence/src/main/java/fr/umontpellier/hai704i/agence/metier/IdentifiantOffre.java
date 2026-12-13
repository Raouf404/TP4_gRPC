package fr.umontpellier.hai704i.agence.metier;

public record IdentifiantOffre(String hotelId, String offreId) {
    private static final String SEPARATEUR = ":";

    public static IdentifiantOffre lire(String texte) {
        int i = texte == null ? -1 : texte.indexOf(SEPARATEUR);
        if (i <= 0 || i == texte.length() - 1) {
            throw new IllegalArgumentException("identifiant d'offre attendu sous la forme hotel:offre, reçu « " + texte + " »");
        }
        return new IdentifiantOffre(texte.substring(0, i), texte.substring(i + 1));
    }

    @Override
    public String toString() {
        return hotelId + SEPARATEUR + offreId;
    }
}
