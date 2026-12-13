package fr.umontpellier.hai704i.comparateur.metier;

public record Photo(byte[] contenu, String typeMedia) {
    public String extension() {
        return switch (typeMedia) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            default -> "bin";
        };
    }
}
