package fr.umontpellier.hai704i.comparateur.metier;

import java.util.List;

public record Resultat(List<OffreComparee> classement, List<EchecRecherche> echecs) {}
