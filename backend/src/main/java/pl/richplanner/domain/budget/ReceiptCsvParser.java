package pl.richplanner.domain.budget;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads a receipt or shopping list from CSV text: one product per row with its name, the price of one piece, the
 * quantity and the price of all pieces. Understands what Polish spreadsheets write (semicolons, decimal commas,
 * "zł" after amounts, a leading "x" or "×" before the quantity) as well as plain comma separated files.
 *
 * <p>The first row may be a header; it is recognised when its price column is not a number. With a header the
 * columns are found by their names (Polish or English), without one they are read in the order name, price of
 * one piece, quantity, total. Nothing is thrown for a bad row: the row is reported and the rest is still read, so
 * the user sees every problem at once.
 */
public final class ReceiptCsvParser {

    public static final int MAX_ITEMS = 2000;
    private static final int MAX_NAME = 120;
    private static final int MAX_REPORTED = 20;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("10000000");
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("100000");
    private static final BigDecimal CENT = new BigDecimal("0.01");

    private ReceiptCsvParser() {}

    /** One row. {@code line} is its line in the file (counting from 1), so a message can point at it. */
    public record Item(int line, String name, BigDecimal unitPrice, BigDecimal quantity, BigDecimal total) {}

    public record Parsed(
            List<Item> items, List<String> warnings, List<String> errors, char delimiter, boolean header, BigDecimal total) {}

    private static final List<String> NAME_NAMES = List.of(
            "nazwa", "nazwa produktu", "produkt", "towar", "opis", "pozycja", "name", "product", "item", "description");
    private static final List<String> UNIT_NAMES = List.of(
            "cena", "cena za sztuke", "cena za szt", "cena jednostkowa", "cena szt", "cena/szt", "cena za 1 szt", "cena 1 szt",
            "cena brutto", "price", "unit price");
    private static final List<String> QUANTITY_NAMES = List.of(
            "ilosc", "ilosc sztuk", "liczba", "liczba sztuk", "szt", "sztuk", "ile", "qty", "quantity", "ilosc/waga");
    private static final List<String> TOTAL_NAMES = List.of(
            "razem", "suma", "wartosc", "wartosc pozycji", "cena razem", "cena lacznie", "lacznie", "kwota", "total",
            "line total", "amount", "do zaplaty", "cena calkowita", "cena za wszystkie sztuki", "cena za calosc", "cena za wszystko");
    private static final Set<String> SUMMARY_ROWS = Set.of(
            "suma", "razem", "total", "do zaplaty", "podsumowanie", "suma koncowa", "lacznie", "wartosc zakupow");

    public static Parsed parse(String text) {
        String clean = text.replace("﻿", "");
        List<String> lines = clean.lines().toList();
        List<Integer> filled = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            if (!lines.get(i).isBlank()) {
                filled.add(i);
            }
        }
        if (filled.isEmpty()) {
            throw new IllegalArgumentException("Plik jest pusty.");
        }

        char delimiter = delimiter(lines, filled);
        List<String> first = split(lines.get(filled.get(0)), delimiter);
        boolean header = first.size() > 1 && !isNumber(first.get(1)) && !first.get(1).isBlank();

        int nameColumn = 0;
        int unitColumn = 1;
        int quantityColumn = 2;
        int totalColumn = 3;
        if (header) {
            List<String> names = first.stream().map(ReceiptCsvParser::normalize).toList();
            Set<Integer> used = new HashSet<>();
            nameColumn = find(names, NAME_NAMES, List.of("nazw", "produkt", "towar"), used);
            totalColumn = find(names, TOTAL_NAMES, List.of("razem", "suma", "laczn", "wszystkie", "calkow", "wartosc"), used);
            quantityColumn = find(names, QUANTITY_NAMES, List.of("ilosc", "szt", "qty", "liczba"), used);
            unitColumn = find(names, UNIT_NAMES, List.of("cena", "price"), used);
            if (nameColumn < 0 || (unitColumn < 0 && totalColumn < 0)) {
                throw new IllegalArgumentException("Nie rozpoznaję nagłówków kolumn (" + String.join("; ", first)
                        + "). Użyj nazw: Nazwa, Cena, Ilość, Razem albo usuń nagłówek, a kolumny będą czytane w tej kolejności.");
            }
        }

        List<Item> items = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int skippedFirst = header ? 1 : 0;
        for (int index = skippedFirst; index < filled.size(); index++) {
            int lineIndex = filled.get(index);
            int lineNumber = lineIndex + 1;
            if (items.size() >= MAX_ITEMS) {
                errors.add("Plik ma więcej niż " + MAX_ITEMS + " pozycji. Podziel go na mniejsze pliki.");
                break;
            }
            List<String> cells = split(lines.get(lineIndex), delimiter);
            if (cells.size() < 3 && !header) {
                report(errors, "Wiersz " + lineNumber + ": za mało kolumn (potrzebne: nazwa, cena za sztukę, ilość, cena razem).");
                continue;
            }
            String name = cell(cells, nameColumn).replaceAll("\\s+", " ").strip();
            if (SUMMARY_ROWS.contains(normalize(name))) {
                report(warnings, "Wiersz " + lineNumber + ": pominięto wiersz podsumowania („" + name + "”), żeby nie liczyć zakupów podwójnie.");
                continue;
            }
            Item item = row(lineNumber, name, cell(cells, unitColumn), cell(cells, quantityColumn), cell(cells, totalColumn), warnings, errors);
            if (item != null) {
                items.add(item);
            }
        }
        if (items.isEmpty() && errors.isEmpty()) {
            errors.add("Plik nie zawiera żadnych pozycji.");
        }
        BigDecimal total = items.stream().map(Item::total).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Parsed(List.copyOf(items), List.copyOf(warnings), List.copyOf(errors), delimiter, header, total);
    }

    private static Item row(int line, String name, String unitText, String quantityText, String totalText,
            List<String> warnings, List<String> errors) {
        String where = "Wiersz " + line + (name.isEmpty() ? "" : " („" + shorten(name) + "”)");
        if (name.isEmpty()) {
            report(errors, where + ": brak nazwy produktu.");
            return null;
        }
        if (name.length() > MAX_NAME) {
            report(errors, where + ": nazwa jest dłuższa niż " + MAX_NAME + " znaków.");
            return null;
        }
        BigDecimal unit;
        BigDecimal quantity;
        BigDecimal total;
        try {
            unit = amount(unitText, "cena za sztukę");
            quantity = quantity(quantityText);
            total = amount(totalText, "cena razem");
        } catch (IllegalArgumentException e) {
            report(errors, where + ": " + e.getMessage());
            return null;
        }
        if (quantity != null && (quantity.signum() <= 0 || quantity.compareTo(MAX_QUANTITY) > 0)) {
            report(errors, where + ": ilość musi być większa od zera.");
            return null;
        }

        if (unit == null && total == null) {
            report(errors, where + ": brak ceny.");
            return null;
        }
        if (total == null) {
            BigDecimal q = quantity == null ? BigDecimal.ONE : quantity;
            total = unit.multiply(q).setScale(2, RoundingMode.HALF_UP);
            report(warnings, where + ": brak ceny razem, obliczono ją z ceny za sztukę × ilość (" + total.toPlainString() + ").");
        } else if (unit == null) {
            BigDecimal q = quantity == null ? BigDecimal.ONE : quantity;
            unit = total.divide(q, 4, RoundingMode.HALF_UP);
            report(warnings, where + ": brak ceny za sztukę, obliczono ją z ceny razem ÷ ilość.");
        }
        if (quantity == null) {
            if (unit.signum() == 0) {
                quantity = BigDecimal.ONE;
            } else {
                BigDecimal guess = total.divide(unit, 4, RoundingMode.HALF_UP);
                if (guess.signum() <= 0 || guess.stripTrailingZeros().scale() > 3) {
                    report(errors, where + ": brak ilości, a z cen nie da się jej wyliczyć.");
                    return null;
                }
                quantity = guess;
                report(warnings, where + ": brak ilości, obliczono ją z ceny razem ÷ cena za sztukę.");
            }
        }
        if (unit.abs().compareTo(MAX_AMOUNT) > 0 || total.abs().compareTo(MAX_AMOUNT) > 0) {
            report(errors, where + ": kwota jest zbyt duża.");
            return null;
        }
        if ((unit.signum() < 0) != (total.signum() < 0) && unit.signum() != 0 && total.signum() != 0) {
            report(errors, where + ": cena za sztukę i cena razem mają przeciwne znaki.");
            return null;
        }

        BigDecimal expected = unit.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
        total = total.setScale(2, RoundingMode.HALF_UP);
        if (total.subtract(expected).abs().compareTo(CENT) > 0) {
            report(warnings, where + ": cena razem (" + total.toPlainString() + ") różni się od ceny za sztukę × ilość ("
                    + expected.toPlainString() + "). Zapisuję cenę razem.");
        }
        if (total.signum() < 0) {
            report(warnings, where + ": kwota ujemna (rabat?). Pomniejszy sumę zakupów.");
        }
        return new Item(line, name, scaled(unit, 2, 4), scaled(quantity, 0, 4), total);
    }

    // ---- columns ----

    private static int find(List<String> header, List<String> exact, List<String> stems, Set<Integer> used) {
        for (String name : exact) {
            for (int i = 0; i < header.size(); i++) {
                if (!used.contains(i) && header.get(i).equals(name)) {
                    used.add(i);
                    return i;
                }
            }
        }
        for (String stem : stems) {
            for (int i = 0; i < header.size(); i++) {
                if (!used.contains(i) && header.get(i).contains(stem)) {
                    used.add(i);
                    return i;
                }
            }
        }
        return -1;
    }

    private static char delimiter(List<String> lines, List<Integer> filled) {
        char best = ';';
        int bestMatches = 0;
        for (char candidate : new char[] {';', '\t', ','}) {
            int matches = 0;
            for (int i = 0; i < Math.min(filled.size(), 10); i++) {
                int cells = split(lines.get(filled.get(i)), candidate).size();
                if (cells >= 3 && cells <= 8) {
                    matches++;
                }
            }
            if (matches > bestMatches) {
                best = candidate;
                bestMatches = matches;
            }
        }
        if (bestMatches == 0) {
            throw new IllegalArgumentException("Nie rozpoznaję układu pliku. Oczekuję kolumn: nazwa produktu, cena za sztukę, ilość, "
                    + "cena razem, rozdzielonych średnikiem, tabulatorem albo przecinkiem (przy przecinku ujmij liczby z przecinkiem dziesiętnym w cudzysłowy).");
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
                cells.add(current.toString().strip());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString().strip());
        return cells;
    }

    private static String cell(List<String> cells, int index) {
        return index < 0 || index >= cells.size() ? "" : cells.get(index);
    }

    private static String normalize(String name) {
        String ascii = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return ascii.replace('ł', 'l').replace('Ł', 'L').toLowerCase(Locale.ROOT)
                .replaceAll("[.:]+$", "").replaceAll("\\s+", " ").strip();
    }

    // ---- numbers ----

    private static boolean isNumber(String text) {
        try {
            return decimal(text) != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** A non-negative or negative price; null when the cell is empty. */
    private static BigDecimal amount(String text, String column) {
        try {
            return decimal(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("„" + text + "” w kolumnie " + column + " nie jest liczbą.");
        }
    }

    private static BigDecimal quantity(String text) {
        String cleaned = text.strip().replaceFirst("^[xX×]\\s*", "");
        try {
            return decimal(cleaned);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("„" + text + "” w kolumnie ilość nie jest liczbą.");
        }
    }

    private static BigDecimal decimal(String raw) {
        String text = raw.strip().replace(" ", "").replace(" ", "").replace('−', '-');
        text = text.replaceAll("(?iu)(zł|pln|zl)$", "");
        if (text.isEmpty()) {
            return null;
        }
        int comma = text.lastIndexOf(',');
        int dot = text.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // both marks: the one that comes last is the decimal mark, the other groups thousands
            text = comma > dot ? text.replace(".", "").replace(',', '.') : text.replace(",", "");
        } else if (comma >= 0) {
            text = text.indexOf(',') == comma ? text.replace(',', '.') : text.replace(",", "");
        } else if (dot >= 0 && text.indexOf('.') != dot) {
            text = text.replace(".", "");
        }
        if (!text.matches("-?\\d+(\\.\\d+)?")) {
            throw new IllegalArgumentException("not a number");
        }
        return new BigDecimal(text);
    }

    private static BigDecimal scaled(BigDecimal value, int min, int max) {
        int scale = Math.max(min, Math.min(max, Math.max(value.stripTrailingZeros().scale(), 0)));
        return value.setScale(scale, RoundingMode.HALF_UP);
    }

    private static void report(List<String> target, String message) {
        if (target.size() < MAX_REPORTED) {
            target.add(message);
        } else if (target.size() == MAX_REPORTED) {
            target.add("…i kolejne uwagi (pokazuję pierwsze " + MAX_REPORTED + ").");
        }
    }

    private static String shorten(String name) {
        return name.length() <= 40 ? name : name.substring(0, 37) + "…";
    }
}
