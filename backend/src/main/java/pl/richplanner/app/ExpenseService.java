package pl.richplanner.app;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.TreeMap;
import pl.richplanner.domain.budget.ReceiptCsvParser;
import pl.richplanner.domain.budget.ReceiptFileName;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.db.Jdbc;

/**
 * Everyday spending: purchases loaded from a CSV receipt or shopping list, kept item by item, and summed by month
 * and category. Reading a file never changes anything; only {@link #importFile} stores it, in one transaction.
 * Invalid input raises {@link IllegalArgumentException} with a message fit to show to the user.
 */
public final class ExpenseService {

    public static final List<String> CATEGORIES =
            List.of("Mieszkanie", "Jedzenie", "Transport", "Rachunki", "Zdrowie", "Rozrywka", "Edukacja", "Inne");

    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
    private static final int MAX_STORE = 60;
    private static final Charset WINDOWS_1250 = Charset.forName("windows-1250");

    private final Database database;
    private final Clock clock;

    public ExpenseService(Database database, Clock clock) {
        this.database = database;
        this.clock = clock;
    }

    // ---- reading a file ----

    public record ItemView(int line, String name, BigDecimal unitPrice, BigDecimal quantity, BigDecimal total) {}

    /** A purchase that already came from a file with exactly the same content. */
    public record Duplicate(long purchaseId, String purchasedOn, String store) {}

    public record Preview(
            String fileName,
            String encoding,
            List<ItemView> items,
            List<String> warnings,
            List<String> errors,
            BigDecimal total,
            Duplicate duplicate,
            LocalDate suggestedDate,
            String suggestedStore) {}

    /** Reads and checks a file without storing anything. The day and shop are only guesses from the file name. */
    public Preview preview(Path file) {
        Loaded loaded = load(file);
        ReceiptFileName.Hints hints = ReceiptFileName.from(file.getFileName().toString(), LocalDate.now(clock));
        return new Preview(
                file.getFileName().toString(),
                loaded.encoding(),
                loaded.parsed().items().stream()
                        .map(i -> new ItemView(i.line(), i.name(), i.unitPrice(), i.quantity(), i.total()))
                        .toList(),
                loaded.warnings(),
                loaded.parsed().errors(),
                loaded.parsed().total(),
                duplicateOf(loaded.sha256()).orElse(null),
                hints.date(),
                hints.store());
    }

    private record Loaded(ReceiptCsvParser.Parsed parsed, String encoding, String sha256, List<String> warnings) {}

    private Loaded load(Path file) {
        byte[] bytes;
        try {
            if (Files.size(file) > MAX_FILE_BYTES) {
                throw new IllegalArgumentException("Plik jest zbyt duży (limit 2 MB).");
            }
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new IllegalArgumentException("Nie udało się odczytać pliku.");
        }
        String encoding = "UTF-8";
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            // Excel in Poland saves "CSV" as Windows-1250 unless told otherwise.
            encoding = "Windows-1250";
            text = new String(bytes, WINDOWS_1250);
        }
        ReceiptCsvParser.Parsed parsed = ReceiptCsvParser.parse(text);
        List<String> warnings = new ArrayList<>(parsed.warnings());
        if (!encoding.equals("UTF-8")) {
            warnings.add(0, "Plik jest w kodowaniu Windows-1250 (tak zapisuje Excel). Sprawdź, czy polskie litery w nazwach się zgadzają.");
        }
        return new Loaded(parsed, encoding, sha256(bytes), warnings);
    }

    private Optional<Duplicate> duplicateOf(String sha256) {
        return database.withConnection(connection -> Jdbc.queryOne(
                connection,
                "SELECT id, purchased_on, store FROM expense_purchase WHERE file_sha256 = ? ORDER BY id DESC LIMIT 1",
                row -> new Duplicate(row.getLong("id"), row.getString("purchased_on"), row.getString("store")),
                sha256));
    }

    // ---- storing ----

    /**
     * @param date             the day of the purchase, as 2026-10-16
     * @param store            optional name of the shop
     * @param category         one of {@link #CATEGORIES}; every item of the file gets it
     * @param confirmDuplicate true when the user knowingly stores a file whose content was stored before
     */
    public record ImportRequest(String date, String store, String category, boolean confirmDuplicate) {}

    public record Stored(long purchaseId, String purchasedOn, String store, int items, BigDecimal total) {}

    public Stored importFile(Path file, ImportRequest request) {
        LocalDate day = day(request.date());
        String category = request.category() == null || request.category().isBlank() ? "Inne" : request.category().strip();
        if (!CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("Wybierz kategorię z listy.");
        }
        String store = request.store() == null || request.store().isBlank() ? null : request.store().strip();
        if (store != null && store.length() > MAX_STORE) {
            throw new IllegalArgumentException("Nazwa sklepu może mieć najwyżej " + MAX_STORE + " znaków.");
        }

        Loaded loaded = load(file);
        if (!loaded.parsed().errors().isEmpty()) {
            throw new IllegalArgumentException("Plik ma błędy, więc niczego nie zapisano. Popraw je i wczytaj plik ponownie.");
        }
        Optional<Duplicate> duplicate = duplicateOf(loaded.sha256());
        if (duplicate.isPresent() && !request.confirmDuplicate()) {
            throw new IllegalArgumentException("Ten plik został już zapisany jako zakupy z dnia " + duplicate.get().purchasedOn()
                    + ". Zaznacz, że chcesz zapisać go ponownie, albo pomiń.");
        }

        ReceiptCsvParser.Parsed parsed = loaded.parsed();
        long id = database.inTransaction(connection -> {
            long purchaseId = Jdbc.insert(
                    connection,
                    "INSERT INTO expense_purchase (purchased_on, store, file_name, file_sha256, imported_at) VALUES (?, ?, ?, ?, ?)",
                    day, store, file.getFileName().toString(), loaded.sha256(), clock.instant());
            int position = 1;
            for (ReceiptCsvParser.Item item : parsed.items()) {
                Jdbc.insert(
                        connection,
                        "INSERT INTO expense_item (purchase_id, position, name, category, unit_price, quantity, total)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?)",
                        purchaseId, position++, item.name(), category, item.unitPrice(), item.quantity(), item.total());
            }
            return purchaseId;
        });
        return new Stored(id, day.toString(), store, parsed.items().size(), parsed.total());
    }

    private LocalDate day(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Podaj datę zakupów.");
        }
        try {
            LocalDate day = LocalDate.parse(text.strip());
            if (day.getYear() < 2000 || day.isAfter(LocalDate.now(clock).plusDays(1))) {
                throw new IllegalArgumentException("Data zakupów musi być z przeszłości (od 2000 roku).");
            }
            return day;
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Podaj datę zakupów w postaci 2026-10-16.");
        }
    }

    // ---- reading what is stored ----

    public record CategoryTotal(String name, BigDecimal total) {}

    public record MonthSummary(String month, BigDecimal total, int purchases, int items, List<CategoryTotal> categories) {}

    private record Line(String day, long purchaseId, String category, BigDecimal total) {}

    /** Spending per month, newest month first, with the largest category first inside each month. */
    public List<MonthSummary> months() {
        List<Line> lines = database.withConnection(connection -> Jdbc.query(
                connection,
                "SELECT p.id AS pid, p.purchased_on AS day, i.category AS category, i.total AS total"
                        + " FROM expense_item i JOIN expense_purchase p ON p.id = i.purchase_id",
                row -> new Line(row.getString("day"), row.getLong("pid"), row.getString("category"), new BigDecimal(row.getString("total")))));

        Map<String, Map<String, BigDecimal>> byMonth = new TreeMap<>(Comparator.reverseOrder());
        Map<String, java.util.Set<Long>> purchases = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Line line : lines) {
            String month = line.day().substring(0, 7);
            byMonth.computeIfAbsent(month, m -> new LinkedHashMap<>()).merge(line.category(), line.total(), BigDecimal::add);
            purchases.computeIfAbsent(month, m -> new java.util.HashSet<>()).add(line.purchaseId());
            counts.merge(month, 1, Integer::sum);
        }
        List<MonthSummary> result = new ArrayList<>();
        for (Map.Entry<String, Map<String, BigDecimal>> entry : byMonth.entrySet()) {
            List<CategoryTotal> categories = entry.getValue().entrySet().stream()
                    .map(e -> new CategoryTotal(e.getKey(), e.getValue()))
                    .sorted(Comparator.comparing(CategoryTotal::total).reversed().thenComparing(CategoryTotal::name))
                    .toList();
            BigDecimal total = categories.stream().map(CategoryTotal::total).reduce(BigDecimal.ZERO, BigDecimal::add);
            result.add(new MonthSummary(entry.getKey(), total, purchases.get(entry.getKey()).size(), counts.get(entry.getKey()), categories));
        }
        return result;
    }

    /** How far back the average of the everyday spending reaches. The current month always counts, in full. */
    public enum Period {
        /** Only the current month, as far as it has gone. */
        THIS_MONTH(1),
        LAST_2(2),
        LAST_3(3),
        LAST_6(6),
        LAST_12(12),
        /** From the month of the first purchase. */
        ALL(Integer.MAX_VALUE),
        /** A number of months chosen by the user (1 to 120). */
        CUSTOM(0);

        private final int months;

        Period(int months) {
            this.months = months;
        }
    }

    /**
     * @param months         calendar months the average is taken over, including months without any purchase; 0 when
     *                       nothing was stored
     * @param from           first month of that window (2026-08), or null
     * @param to             last month of that window (the current one), or null
     * @param monthlyTotal   average spending per month
     * @param categories     the same per category, largest first
     */
    public record Average(int months, String from, String to, BigDecimal monthlyTotal, List<CategoryTotal> categories) {}

    /**
     * Average monthly everyday spending, so it can be counted in the household budget. The window ends with the
     * current month and never reaches back before the first stored purchase, so months before the user started
     * keeping receipts do not water the average down. A month in the window with no purchases counts as zero.
     */
    public Average average(Period period) {
        return average(period, null);
    }

    /** Longest custom window, in months. */
    public static final int MAX_CUSTOM_MONTHS = 120;

    /** @param customMonths how many months back, counting the current one; used only with {@link Period#CUSTOM} */
    public Average average(Period period, Integer customMonths) {
        if (period == null) {
            throw new IllegalArgumentException("Wybierz okres, z którego liczyć średnią.");
        }
        int back = period.months;
        if (period == Period.CUSTOM) {
            if (customMonths == null || customMonths < 1 || customMonths > MAX_CUSTOM_MONTHS) {
                throw new IllegalArgumentException("Liczba miesięcy musi być od 1 do " + MAX_CUSTOM_MONTHS + ".");
            }
            back = customMonths;
        }
        YearMonth current = YearMonth.now(clock);
        List<MonthSummary> stored = months().stream().filter(m -> !YearMonth.parse(m.month()).isAfter(current)).toList();
        if (stored.isEmpty()) {
            return new Average(0, null, null, BigDecimal.ZERO.setScale(2), List.of());
        }
        YearMonth first = stored.stream().map(m -> YearMonth.parse(m.month())).min(Comparator.naturalOrder()).orElseThrow();
        YearMonth start = period == Period.ALL ? first : YearMonth.from(current.minusMonths(back - 1L));
        if (start.isBefore(first)) {
            start = first;
        }
        YearMonth window = start;
        int count = (int) (java.time.temporal.ChronoUnit.MONTHS.between(start, current) + 1);

        Map<String, BigDecimal> sums = new LinkedHashMap<>();
        for (MonthSummary month : stored) {
            if (YearMonth.parse(month.month()).isBefore(window)) {
                continue;
            }
            for (CategoryTotal category : month.categories()) {
                sums.merge(category.name(), category.total(), BigDecimal::add);
            }
        }
        BigDecimal divisor = BigDecimal.valueOf(count);
        List<CategoryTotal> categories = sums.entrySet().stream()
                .map(e -> new CategoryTotal(e.getKey(), e.getValue().divide(divisor, 2, java.math.RoundingMode.HALF_UP)))
                .sorted(Comparator.comparing(CategoryTotal::total).reversed().thenComparing(CategoryTotal::name))
                .toList();
        // the total is the sum of the rounded parts, so the lines of the budget always add up to it
        BigDecimal total = categories.stream().map(CategoryTotal::total).reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        return new Average(count, start.toString(), current.toString(), total, categories);
    }

    public record ItemRow(String name, String category, BigDecimal unitPrice, BigDecimal quantity, BigDecimal total) {}

    public record PurchaseView(long id, String purchasedOn, String store, String fileName, BigDecimal total, List<ItemRow> items) {}

    /** Every purchase of one month (2026-10), newest day first, with its items. */
    public List<PurchaseView> month(String month) {
        YearMonth parsed;
        try {
            parsed = YearMonth.parse(month == null ? "" : month.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Podaj miesiąc w postaci 2026-10.");
        }
        String from = parsed.atDay(1).toString();
        String to = parsed.atEndOfMonth().toString();
        return database.withConnection(connection -> {
            record Head(long id, String day, String store, String fileName) {}
            List<Head> heads = Jdbc.query(
                    connection,
                    "SELECT id, purchased_on, store, file_name FROM expense_purchase WHERE purchased_on BETWEEN ? AND ?"
                            + " ORDER BY purchased_on DESC, id DESC",
                    row -> new Head(row.getLong("id"), row.getString("purchased_on"), row.getString("store"), row.getString("file_name")),
                    from, to);
            List<PurchaseView> result = new ArrayList<>();
            for (Head head : heads) {
                List<ItemRow> items = Jdbc.query(
                        connection,
                        "SELECT name, category, unit_price, quantity, total FROM expense_item WHERE purchase_id = ? ORDER BY position",
                        row -> new ItemRow(
                                row.getString("name"),
                                row.getString("category"),
                                new BigDecimal(row.getString("unit_price")),
                                new BigDecimal(row.getString("quantity")),
                                new BigDecimal(row.getString("total"))),
                        head.id());
                BigDecimal total = items.stream().map(ItemRow::total).reduce(BigDecimal.ZERO, BigDecimal::add);
                result.add(new PurchaseView(head.id(), head.day(), head.store(), head.fileName(), total, items));
            }
            return result;
        });
    }

    /** Removes every purchase of one month (2026-10) with its items. Returns how many purchases went. */
    public int deleteMonth(String month) {
        YearMonth parsed;
        try {
            parsed = YearMonth.parse(month == null ? "" : month.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Podaj miesiąc w postaci 2026-10.");
        }
        int removed = database.withConnection(connection -> Jdbc.update(
                connection,
                "DELETE FROM expense_purchase WHERE purchased_on BETWEEN ? AND ?",
                parsed.atDay(1).toString(), parsed.atEndOfMonth().toString()));
        if (removed == 0) {
            throw new NoSuchElementException("W tym miesiącu nie ma zapisanych zakupów.");
        }
        return removed;
    }

    public void delete(long purchaseId) {
        int removed = database.withConnection(connection ->
                Jdbc.update(connection, "DELETE FROM expense_purchase WHERE id = ?", purchaseId));
        if (removed == 0) {
            throw new NoSuchElementException("Nie znaleziono tych zakupów.");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
