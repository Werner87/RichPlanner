package pl.richplanner.infra.market;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import pl.richplanner.domain.market.PricePoint;

/**
 * Reads daily prices from a CSV file, so history can be loaded without any connection. Understands the
 * files that Stooq and Yahoo Finance offer for download (English or Polish headers) and similar ones:
 * a header row with a date column and a closing-price column, comma, semicolon or tab separated, dates as
 * 2024-01-31 or 31.01.2024, and prices with a dot or a comma as the decimal mark.
 */
public final class CsvPriceParser {

    private CsvPriceParser() {}

    public record Parsed(List<PricePoint> points, List<String> notes) {}

    private static final List<String> DATE_NAMES = List.of("date", "data", "day", "dzien");
    private static final List<String> CLOSE_NAMES = List.of("close", "zamkniecie", "kurs zamkniecia", "price", "cena", "last");
    private static final List<String> ADJ_NAMES = List.of("adj close", "adj_close", "adjclose", "adjusted close", "adj. close");
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd.MM.yyyy"),
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"));

    public static Parsed parse(String text) {
        List<String> lines = text.replace("\uFEFF", "").lines().filter(l -> !l.isBlank()).toList();
        if (lines.size() < 3) {
            throw new IllegalArgumentException("Plik ma za mało wierszy. Potrzebny jest nagłówek i co najmniej dwa notowania.");
        }
        char delimiter = delimiter(lines.get(0));
        List<String> header = split(lines.get(0), delimiter).stream().map(CsvPriceParser::normalize).toList();
        int dateColumn = indexOf(header, DATE_NAMES);
        int closeColumn = indexOf(header, CLOSE_NAMES);
        int adjColumn = indexOf(header, ADJ_NAMES);
        if (dateColumn < 0 || closeColumn < 0) {
            throw new IllegalArgumentException(
                    "Nie rozpoznaję kolumn pliku. Potrzebuję nagłówka z kolumną daty (Date lub Data) i ceny zamknięcia (Close lub Zamkniecie).");
        }

        TreeMap<LocalDate, PricePoint> byDay = new TreeMap<>();
        int skipped = 0;
        for (String line : lines.subList(1, lines.size())) {
            List<String> cells = split(line, delimiter);
            try {
                LocalDate day = date(cell(cells, dateColumn));
                BigDecimal close = number(cell(cells, closeColumn));
                BigDecimal adj = adjColumn < 0 ? close : number(cell(cells, adjColumn));
                byDay.put(day, new PricePoint(day, close, adj));
            } catch (IllegalArgumentException | DateTimeParseException e) {
                skipped++;
            }
        }
        if (byDay.size() < 2) {
            throw new IllegalArgumentException("W pliku nie ma wystarczająco poprawnych notowań (wiersze z datą i dodatnią ceną).");
        }
        List<String> notes = new ArrayList<>();
        if (skipped > 0) {
            notes.add("Pominięto " + skipped + " wierszy bez poprawnej daty lub ceny.");
        }
        if (adjColumn < 0) {
            notes.add("Plik nie ma ceny skorygowanej o dywidendy, więc test historii użyje zwykłej ceny zamknięcia. "
                    + "Dla funduszy dystrybucyjnych wynik pominie dywidendy.");
        }
        return new Parsed(List.copyOf(byDay.values()), notes);
    }

    private static char delimiter(String header) {
        char best = ',';
        long bestCount = -1;
        for (char candidate : new char[] {';', '\t', ','}) {
            long count = header.chars().filter(c -> c == candidate).count();
            if (count > bestCount) {
                best = candidate;
                bestCount = count;
            }
        }
        return best;
    }

    private static List<String> split(String line, char delimiter) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (char c : line.toCharArray()) {
            if (c == '"') {
                quoted = !quoted;
            } else if (c == delimiter && !quoted) {
                cells.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString().trim());
        return cells;
    }

    private static String normalize(String name) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return ascii.toLowerCase(Locale.ROOT).trim();
    }

    private static int indexOf(List<String> header, List<String> names) {
        for (String name : names) {
            int index = header.indexOf(name);
            if (index >= 0) {
                return index;
            }
        }
        return -1;
    }

    private static String cell(List<String> cells, int index) {
        if (index >= cells.size()) {
            throw new IllegalArgumentException("short row");
        }
        return cells.get(index);
    }

    private static LocalDate date(String text) {
        for (DateTimeFormatter format : DATE_FORMATS) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        throw new IllegalArgumentException("date");
    }

    private static BigDecimal number(String text) {
        String cleaned = text.replace(" ", "").replace("\u00a0", "");
        if (cleaned.isEmpty() || cleaned.equalsIgnoreCase("null") || cleaned.equalsIgnoreCase("nan")) {
            throw new IllegalArgumentException("empty");
        }
        if (cleaned.contains(",") && cleaned.contains(".")) {
            cleaned = cleaned.replace(",", "");
        } else if (cleaned.contains(",")) {
            cleaned = cleaned.replace(",", ".");
        }
        BigDecimal value = new BigDecimal(cleaned);
        if (value.signum() <= 0) {
            throw new IllegalArgumentException("not positive");
        }
        return value;
    }
}