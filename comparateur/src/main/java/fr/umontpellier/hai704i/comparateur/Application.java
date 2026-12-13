package fr.umontpellier.hai704i.comparateur;

import fr.umontpellier.hai704i.comparateur.cli.Console;
import fr.umontpellier.hai704i.comparateur.grpc.AgenceGrpc;
import fr.umontpellier.hai704i.comparateur.metier.Comparateur;
import io.grpc.ManagedChannelBuilder;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
        SpringApplication.run(Application.class, args).close();
    }

    @Bean(destroyMethod = "fermer")
    Agences agences(ComparateurConfig config) {
        return new Agences(config.agences().stream()
                .map(a -> new AgenceGrpc(a.nom(),
                        ManagedChannelBuilder.forAddress(a.hote(), a.port()).usePlaintext().build(),
                        config.delai()))
                .toList());
    }

    @Bean
    Comparateur comparateur(Agences agences) {
        return new Comparateur(agences.liste());
    }

    @Bean
    @ConditionalOnProperty(name = "comparateur.console", havingValue = "true", matchIfMissing = true)
    CommandLineRunner console(Comparateur comparateur) {
        return args -> new Console(comparateur,
                new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)), System.out).lancer();
    }

    record Agences(List<AgenceGrpc> liste) {
        void fermer() {
            liste.forEach(AgenceGrpc::close);
        }
    }
}
