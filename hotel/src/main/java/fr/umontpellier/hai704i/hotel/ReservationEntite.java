package fr.umontpellier.hai704i.hotel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;

/**
 * La ligne de la table RESERVATION. La clé d'idempotence est enregistrée AVEC la réservation, dans la même
 * ligne : après un redémarrage, un rejeu est toujours reconnu (A3.2.3). La contrainte d'unicité (agence, clé)
 * garantit, au niveau de la base, qu'une même demande ne peut pas créer deux réservations.
 */
@Entity
@Table(name = "reservation",
       uniqueConstraints = @UniqueConstraint(name = "uk_agence_cle", columnNames = {"agence", "cle_idempotence"}))
public class ReservationEntite {

    @Id
    @GeneratedValue
    private Long id;

    @Column(nullable = false, unique = true)
    private String reference;
    @Column(nullable = false)
    private String agence;
    @Column(name = "cle_idempotence", nullable = false)
    private String cleIdempotence;
    @Column(nullable = false)
    private String offreId;
    @Column(nullable = false)
    private LocalDate arrivee;
    @Column(nullable = false)
    private LocalDate depart;
    private int nbPersonnes;
    @Column(nullable = false)
    private String nom;
    @Column(nullable = false)
    private String prenom;
    private long prixCentimes;

    protected ReservationEntite() {
        // pour JPA
    }

    static ReservationEntite de(Reservation r) {
        var e = new ReservationEntite();
        e.reference = r.reference();
        e.agence = r.agence();
        e.cleIdempotence = r.cleIdempotence();
        e.offreId = r.offreId();
        e.arrivee = r.arrivee();
        e.depart = r.depart();
        e.nbPersonnes = r.nbPersonnes();
        e.nom = r.nom();
        e.prenom = r.prenom();
        e.prixCentimes = r.prixCentimes();
        return e;
    }

    Reservation versMetier() {
        return new Reservation(reference, agence, cleIdempotence, offreId, arrivee, depart, nbPersonnes,
                nom, prenom, prixCentimes);
    }
}
