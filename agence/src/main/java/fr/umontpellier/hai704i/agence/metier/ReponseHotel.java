package fr.umontpellier.hai704i.agence.metier;

import java.util.List;

public record ReponseHotel(String hotelId, String hotel, List<Offre> offres, Echec echec) {}
