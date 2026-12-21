package pl.richplanner.domain.budget;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses the day and the shop of a purchase from the name of its file, e.g. {@code paragon-carrefour-2026-10-16.csv}.
 * Only a convenience that pre-fills two fields: when nothing sensible is found, the parts are simply null and the
 * caller keeps its defaults. It never throws.
 */
public final class ReceiptFileName {

    private ReceiptFileName() {}

    /** Either part may be null. */
    public record Hints(LocalDate date, String store) {}

    private static final int MAX_STORE = 60;
    private static final int FIRST_YEAR = 2000;

    // Tried in this order; a longer, less ambiguous form comes before a shorter one.
    private static final List<Pattern> YEAR_FIRST = List.of(
            Pattern.compile("(?<!\\d)(\\d{4})[-_. ](\\d{1,2})[-_. ](\\d{1,2})(?!\\d)"),
            Pattern.compile("(?<!\\d)(\\d{4})(\\d{2})(\\d{2})(?!\\d)"));
    private static final List<Pattern> DAY_FIRST = List.of(
            Pattern.compile("(?<!\\d)(\\d{1,2})[-_. ](\\d{1,2})[-_. ](\\d{4})(?!\\d)"),
            Pattern.compile("(?<!\\d)(\\d{2})(\\d{2})(\\d{4})(?!\\d)"),
            Pattern.compile("(?<!\\d)(\\d{1,2})[-_.](\\d{1,2})[-_.](\\d{2})(?!\\d)"));

    /** Words that describe the kind of file rather than the shop. */
    private static final Set<String> GENERIC = Set.of(
            "paragon", "paragony", "receipt", "receipts", "zakupy", "zakup", "lista", "list", "rachunek", "wydatki",
            "wydatek", "expenses", "expense", "export", "eksport", "plik", "file", "dane", "data", "nr", "kopia", "copy",
            "csv", "txt", "final", "nowy", "new");

    public static Hints from(String fileName, LocalDate today) {
        try {
            String name = stripExtension(fileName == null ? "" : fileName.strip());
            Found found = date(name, today);
            String rest = found == null ? name : name.substring(0, found.start()) + " " + name.substring(found.end());
            return new Hints(found == null ? null : found.date(), store(rest));
        } catch (RuntimeException e) {
            return new Hints(null, null);
        }
    }

    private record Found(LocalDate date, int start, int end) {}

    private static Found date(String name, LocalDate today) {
        for (Pattern pattern : YEAR_FIRST) {
            Found found = firstValid(pattern, name, today, true);
            if (found != null) {
                return found;
            }
        }
        for (Pattern pattern : DAY_FIRST) {
            Found found = firstValid(pattern, name, today, false);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Found firstValid(Pattern pattern, String name, LocalDate today, boolean yearFirst) {
        Matcher matcher = pattern.matcher(name);
        while (matcher.find()) {
            int a = Integer.parseInt(matcher.group(1));
            int b = Integer.parseInt(matcher.group(2));
            int c = Integer.parseInt(matcher.group(3));
            int year = yearFirst ? a : c;
            int day = yearFirst ? c : a;
            if (year < 100) {
                year += 2000;
            }
            try {
                LocalDate date = LocalDate.of(year, b, day);
                // the same rule the import applies, so a hint can never be refused afterwards
                if (date.getYear() >= FIRST_YEAR && !date.isAfter(today.plusDays(1))) {
                    return new Found(date, matcher.start(), matcher.end());
                }
            } catch (DateTimeException ignored) {
                // not a real date (e.g. 31.02), try the next match
            }
        }
        return null;
    }

    private static String store(String text) {
        List<String> words = new ArrayList<>();
        for (String token : text.split("[\\s_\\-.,;()\\[\\]]+")) {
            if (token.length() < 2 || token.chars().allMatch(Character::isDigit)) {
                continue;
            }
            if (GENERIC.contains(token.toLowerCase(Locale.ROOT))) {
                continue;
            }
            words.add(token);
        }
        if (words.isEmpty()) {
            return null;
        }
        String joined = String.join(" ", words);
        // "carrefour" or "CARREFOUR" read better as "Carrefour"; a mixed-case name is left as the user typed it
        if (joined.equals(joined.toLowerCase(Locale.ROOT)) || joined.equals(joined.toUpperCase(Locale.ROOT))) {
            joined = capitalize(joined);
        }
        return joined.length() <= MAX_STORE ? joined : joined.substring(0, MAX_STORE).strip();
    }

    private static String capitalize(String text) {
        StringBuilder result = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!word.isEmpty()) {
                result.append(result.length() == 0 ? "" : " ")
                        .append(word.substring(0, 1).toUpperCase(Locale.ROOT))
                        .append(word.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return result.toString();
    }

    private static String stripExtension(String name) {
        return name.replaceFirst("\\.[A-Za-z]{2,4}$", "");
    }
}