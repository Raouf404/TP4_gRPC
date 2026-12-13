package fr.umontpellier.hai704i.comparateur;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("comparateur")
public record ComparateurConfig(Duration delai, boolean console, List<Adresse> agences) {
    public record Adresse(String nom, String hote, int port) {}
}
