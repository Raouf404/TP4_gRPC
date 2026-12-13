package fr.umontpellier.hai704i.comparateur.metier;

import java.util.UUID;

public record DemandeReservation(String cleIdempotence, String offreId, Recherche sejour, Client client) {
    public static DemandeReservation nouvelle(String offreId, Recherche sejour, Client client) {
        return new DemandeReservation(UUID.randomUUID().toString(), offreId, sejour, client);
    }
}
