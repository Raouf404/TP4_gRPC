package fr.umontpellier.hai704i.agence.metier;

public record Echec(Cause cause, String detail) {

    public enum Cause {
        TROP_LENT(true, "n'a pas répondu à temps"),
        INJOIGNABLE(true, "injoignable ou indisponible"),
        PANNE_HOTEL(true, "en panne"),
        ACCES_REFUSE(false, "refuse notre agence"),
        DEMANDE_REFUSEE(false, "refuse la demande"),
        OFFRE_INCONNUE(false, "ne connaît pas cette offre"),
        CHAMBRE_PRISE(false, "a déjà loué la chambre"),
        CLE_REUTILISEE(false, "a déjà reçu cette clé pour une autre demande");

        public final boolean panne;
        public final String libelle;

        Cause(boolean panne, String libelle) {
            this.panne = panne;
            this.libelle = libelle;
        }
    }
}
