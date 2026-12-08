package fr.umontpellier.hai704i.hotel;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Où sont gardées les réservations. Le service ne connaît que cette interface :
 * en production c'est JPA/H2 (ReservationsJpa), dans les tests une simple liste en mémoire.
 */
interface Reservations {

    /** La réservation déjà faite par cette agence sous cette clé, s'il y en a une. */
    Optional<Reservation> parCle(String agence, String cleIdempotence);

    /** La chambre est-elle déjà réservée pour au moins une des nuits de [arrivee, depart[ ? */
    boolean chambrePrise(String offreId, LocalDate arrivee, LocalDate depart);

    Reservation enregistrer(Reservation reservation);
}
