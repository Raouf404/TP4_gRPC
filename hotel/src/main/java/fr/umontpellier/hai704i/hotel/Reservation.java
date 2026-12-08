package fr.umontpellier.hai704i.hotel;

import java.time.LocalDate;

/** Une réservation, côté métier : sans rien de JPA ni de gRPC. */
record Reservation(String reference, String agence, String cleIdempotence, String offreId,
                   LocalDate arrivee, LocalDate depart, int nbPersonnes,
                   String nom, String prenom, long prixCentimes) {

    /** Même demande que celle déjà enregistrée sous cette clé ? (sinon : clé réutilisée pour autre chose) */
    boolean memeDemande(String offreId, LocalDate arrivee, LocalDate depart, int nbPersonnes,
                        String nom, String prenom) {
        return this.offreId.equals(offreId) && this.arrivee.equals(arrivee) && this.depart.equals(depart)
                && this.nbPersonnes == nbPersonnes && this.nom.equals(nom) && this.prenom.equals(prenom);
    }
}
