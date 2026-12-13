package fr.umontpellier.hai704i.comparateur.metier;

public interface Ecouteur {
    void offre(OffreComparee offre);

    void echec(EchecRecherche echec);
}
