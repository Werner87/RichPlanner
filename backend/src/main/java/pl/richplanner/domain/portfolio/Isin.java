package pl.richplanner.domain.portfolio;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * An ISIN (ISO 6166): 2-letter country prefix, 9 alphanumeric characters and a Luhn check digit.
 * Constructing one validates it, so a held {@code Isin} is always well-formed. The check digit catches
 * typos but cannot tell whether the ISIN belongs to the ETF the user thinks it does.
 */
public record Isin(String value) {

    private static final Pattern FORMAT = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");

    /** Domicile names for the prefixes most common among ETFs; others are simply not named. */
    private static final Map<String, String> DOMICILES = Map.ofEntries(
            Map.entry("IE", "Irlandia"),
            Map.entry("LU", "Luksemburg"),
            Map.entry("DE", "Niemcy"),
            Map.entry("FR", "Francja"),
            Map.entry("NL", "Holandia"),
            Map.entry("US", "USA"),
            Map.entry("GB", "Wielka Brytania"),
            Map.entry("PL", "Polska"),
            Map.entry("CH", "Szwajcaria"),
            Map.entry("JE", "Jersey"),
            Map.entry("SE", "Szwecja"));

    public Isin {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches() || !hasValidCheckDigit(value)) {
            throw new IllegalArgumentException("Nieprawidłowy ISIN: " + value);
        }
    }

    /** Accepts any case and surrounding spaces. */
    public static Isin parse(String input) {
        return new Isin(input.strip().toUpperCase(Locale.ROOT));
    }

    public String countryCode() {
        return value.substring(0, 2);
    }

    /** Country of registration of the fund, when the prefix is a known one. */
    public Optional<String> domicile() {
        return Optional.ofNullable(DOMICILES.get(countryCode()));
    }

    /** Letters become two digits (A=10 ... Z=35), then the Luhn algorithm runs over the whole string. */
    private static boolean hasValidCheckDigit(String isin) {
        StringBuilder digits = new StringBuilder();
        for (char ch : isin.toCharArray()) {
            if (Character.isDigit(ch)) {
                digits.append(ch);
            } else {
                digits.append(ch - 'A' + 10);
            }
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
}
