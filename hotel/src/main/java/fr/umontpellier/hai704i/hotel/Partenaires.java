package fr.umontpellier.hai704i.hotel;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Les agences partenaires, lues dans la configuration (hotel.agences.*), jamais dans le code (A3.1.3).
 *
 * <pre>
 * hotel.agences.agence1.secret=${SECRET_AGENCE1:secret-agence-1}
 * hotel.agences.agence1.tarif-pourcent=90
 * hotel.agences.agence1.peut-reserver=true
 * </pre>
 */
@ConfigurationProperties("hotel")
public record Partenaires(Map<String, Partenaire> agences) {

    public Partenaires {
        agences = agences == null ? Map.of() : Map.copyOf(agences);
    }

    /**
     * @param secret       secret partagé, envoyé par l'agence en métadonnée à chaque appel
     * @param tarifPourcent prix partenaire en pourcentage du prix de base (90 = 10 % de remise)
     * @param peutReserver false : l'agence peut chercher et consulter, pas réserver (PERMISSION_DENIED)
     */
    public record Partenaire(String secret, int tarifPourcent, boolean peutReserver) {

        /** Le prix partenaire, arrondi au centime le plus proche. Le prix de base ne sort jamais de l'hôtel. */
        long prix(long prixBaseCentimes) {
            return (prixBaseCentimes * tarifPourcent + 50) / 100;
        }
    }
}
