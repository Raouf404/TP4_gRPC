package fr.umontpellier.hai704i.hotel;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** Les réservations, dans la base H2 en fichier (elles survivent à un redémarrage). */
@Repository
class ReservationsJpa implements Reservations {

    private final ReservationEntiteDepot depot;

    ReservationsJpa(ReservationEntiteDepot depot) {
        this.depot = depot;
    }

    @Override
    public Optional<Reservation> parCle(String agence, String cleIdempotence) {
        return depot.findByAgenceAndCleIdempotence(agence, cleIdempotence).map(ReservationEntite::versMetier);
    }

    @Override
    public boolean chambrePrise(String offreId, LocalDate arrivee, LocalDate depart) {
        return depot.existsByOffreIdAndArriveeBeforeAndDepartAfter(offreId, depart, arrivee);
    }

    @Override
    public Reservation enregistrer(Reservation reservation) {
        // save() est transactionnel : la ligne est validée (commit) avant le retour.
        return depot.save(ReservationEntite.de(reservation)).versMetier();
    }
}
