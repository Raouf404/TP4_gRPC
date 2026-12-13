package fr.umontpellier.hai704i.comparateur.metier;

public class AgenceIndisponible extends RuntimeException {
    public AgenceIndisponible(String message) {
        super(message);
    }
}
