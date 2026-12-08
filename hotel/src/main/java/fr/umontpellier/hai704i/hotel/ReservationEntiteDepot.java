package fr.umontpellier.hai704i.hotel;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data écrit les requêtes à partir des noms de méthodes. */
public interface ReservationEntiteDepot extends JpaRepository<ReservationEntite, Long> {

    Optional<ReservationEntite> findByAgenceAndCleIdempotence(String agence, String cleIdempotence);

    /**
     * Chevauchement de [a1, d1[ et [a2, d2[ : a1 < d2 et d1 > a2.
     * Appelée avec (offreId, depart demandé, arrivee demandée).
     */
    boolean existsByOffreIdAndArriveeBeforeAndDepartAfter(String offreId, LocalDate depart, LocalDate arrivee);
}
