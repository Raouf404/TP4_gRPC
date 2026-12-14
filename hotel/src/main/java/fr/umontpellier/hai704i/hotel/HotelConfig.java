package fr.umontpellier.hai704i.hotel;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("hotel")
public record HotelConfig(String nom, int categorie, String pays, String ville, String rue, String numero,
                          Path offres, Path photos, boolean annulationGratuite) {}
