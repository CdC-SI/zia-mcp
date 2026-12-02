package zas.admin.zia.mcp.navs;

import java.util.regex.Pattern;

/**
 * Numéro AVS (NAVS13) validé : 13 chiffres, préfixe {@code 756} (Suisse) et clé de contrôle EAN-13.
 *
 * @param digits les 13 chiffres, sans séparateur
 */
public record Navs(String digits) {

    private static final Pattern SEPARATORS = Pattern.compile("[\\s.\\-]");
    private static final Pattern THIRTEEN_DIGITS = Pattern.compile("\\d{13}");

    public Navs {
        if (digits == null || !THIRTEEN_DIGITS.matcher(digits).matches() || !digits.startsWith("756")
                || !hasValidChecksum(digits)) {
            throw new IllegalArgumentException("NAVS invalide");
        }
    }

    /**
     * NAVS saisi avec ou sans séparateurs (points, espaces, tirets).
     *
     * @throws IllegalArgumentException avec un message lisible (format, préfixe ou clé de contrôle), sans le numéro
     */
    public static Navs parse(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("le NAVS est vide");
        }
        String digits = SEPARATORS.matcher(input.strip()).replaceAll("");
        if (!THIRTEEN_DIGITS.matcher(digits).matches()) {
            throw new IllegalArgumentException("un NAVS compte 13 chiffres (ex. 756.1234.5678.97)");
        }
        if (!digits.startsWith("756")) {
            throw new IllegalArgumentException("un NAVS commence par 756");
        }
        if (!hasValidChecksum(digits)) {
            throw new IllegalArgumentException("la clé de contrôle du NAVS est incorrecte (faute de frappe probable)");
        }
        return new Navs(digits);
    }

    /** Clé EAN-13 : poids 1 et 3 alternés sur les 12 premiers chiffres, le 13e complète la somme à la dizaine. */
    static boolean hasValidChecksum(String digits) {
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            int digit = digits.charAt(i) - '0';
            sum += i % 2 == 0 ? digit : digit * 3;
        }
        return (10 - sum % 10) % 10 == digits.charAt(12) - '0';
    }

    /** Format d'affichage {@code 756.1234.5678.97}. */
    public String formatted() {
        return digits.substring(0, 3) + "." + digits.substring(3, 7) + "." + digits.substring(7, 11) + "."
                + digits.substring(11);
    }

    @Override
    public String toString() {
        return formatted();
    }
}
