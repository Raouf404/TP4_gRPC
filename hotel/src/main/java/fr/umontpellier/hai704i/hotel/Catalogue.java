package fr.umontpellier.hai704i.hotel;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
class Catalogue {
    private final List<Chambre> chambres;

    Catalogue(HotelConfig config) {
        Path csv = config.offres();
        try (var lignes = Files.lines(csv)) {
            chambres = lignes.skip(1).filter(l -> !l.isBlank()).map(l -> l.split(";", -1))
                    .map(c -> new Chambre(c[0], c[1], Integer.parseInt(c[2]), Long.parseLong(c[3]), c[4]))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("CSV des offres illisible : " + csv, e);
        }
    }

    List<Chambre> toutes() {
        return chambres;
    }

    Optional<Chambre> parId(String id) {
        return chambres.stream().filter(c -> c.id().equals(id)).findFirst();
    }
}
