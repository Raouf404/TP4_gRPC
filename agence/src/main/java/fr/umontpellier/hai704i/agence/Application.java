package fr.umontpellier.hai704i.agence;

import fr.umontpellier.hai704i.agence.grpc.HotelGrpc;
import fr.umontpellier.hai704i.agence.grpc.ServiceAgenceImpl;
import fr.umontpellier.hai704i.agence.metier.Agence;
import fr.umontpellier.hai704i.agence.metier.Recherche;
import fr.umontpellier.hai704i.agence.metier.ReponseHotel;
import io.grpc.Grpc;
import io.grpc.InsecureChannelCredentials;
import io.grpc.ManagedChannel;
import io.grpc.TlsChannelCredentials;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@ConfigurationPropertiesScan
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }

    @Bean
    Hotels hotels(AgenceConfig config) {
        return new Hotels(config.hotels().stream()
                .map(h -> new HotelGrpc(h.id(), h.nom(), canal(h),
                        config.id(), config.secret(), config.delai()))
                .toList());
    }

    private static ManagedChannel canal(AgenceConfig.Adresse h) {
        try {
            var creds = h.certificat() == null || h.certificat().isBlank()
                    ? InsecureChannelCredentials.create()
                    : TlsChannelCredentials.newBuilder().trustManager(new File(h.certificat())).build();
            return Grpc.newChannelBuilderForAddress(h.hote(), h.port(), creds).build();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Bean
    ServiceAgenceImpl serviceAgence(Hotels hotels) {
        return new ServiceAgenceImpl(hotels.liste());
    }

    @Bean
    @ConditionalOnProperty(name = "agence.demo", havingValue = "true")
    CommandLineRunner recherche(Hotels hotels,
                                @Value("${arrivee:2027-04-10}") String arrivee,
                                @Value("${depart:2027-04-12}") String depart,
                                @Value("${personnes:2}") int personnes) {
        return args -> new Agence(hotels.liste())
                .rechercher(new Recherche(LocalDate.parse(arrivee), LocalDate.parse(depart), personnes))
                .forEach(Application::afficher);
    }

    private static void afficher(ReponseHotel r) {
        if (r.echec() != null) {
            var e = r.echec();
            System.out.printf("%s : %s — %s [%s]%n", r.hotel(), e.cause().panne ? "PANNE" : "REFUS",
                    e.cause().libelle, e.detail());
            return;
        }
        System.out.printf("%s : %d offre(s)%n", r.hotel(), r.offres().size());
        r.offres().forEach(o -> System.out.printf(Locale.FRANCE, "  n° %s  %s, %d lits : %.2f EUR%n",
                o.id(), o.typeChambre(), o.nbLits(), o.prixCentimes() / 100.0));
    }
}
