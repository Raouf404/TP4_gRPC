package fr.umontpellier.hai704i.agence;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("agence")
public record AgenceConfig(String id, String secret, Duration delai, List<Adresse> hotels) {
    public record Adresse(String id, String nom, String hote, int port, String certificat) {}
}
