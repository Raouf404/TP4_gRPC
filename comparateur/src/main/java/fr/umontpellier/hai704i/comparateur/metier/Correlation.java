package fr.umontpellier.hai704i.comparateur.metier;

import java.util.UUID;

/**
 * C1 : un identifiant par action de l'utilisateur, commun à toutes les agences interrogées. Le métier le tire,
 * la couche d'accès le lit sur le même fil d'exécution, au moment de lancer l'appel.
 */
public final class Correlation {
    private static final ThreadLocal<String> COURANTE = new ThreadLocal<>();

    private Correlation() {}

    static void nouvelle() {
        COURANTE.set(UUID.randomUUID().toString());
    }

    public static String courante() {
        return COURANTE.get();
    }
}
