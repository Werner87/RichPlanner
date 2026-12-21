package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.DataResetService.Scope;
import pl.richplanner.infra.db.Database;

class DataResetServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T10:15:30Z"), ZoneOffset.UTC);

    @TempDir
    Path temp;

    private Path data;
    private Database database;
    private DataResetService service;

    @BeforeEach
    void setUp() throws IOException {
        data = Files.createDirectories(temp.resolve("data"));
        database = Database.open(data.resolve("richplanner.db"));
        service = new DataResetService(database, new BackupService(database, data, "0.1.0", CLOCK), data, CLOCK);
        seed();
    }

    private void exec(String... statements) {
        database.runInTransaction(connection -> {
            try (Statement statement = connection.createStatement()) {
                for (String sql : statements) {
                    statement.execute(sql);
                }
            }
        });
    }

    /** A small but complete data set touching every table. */
    private void seed() throws IOException {
        exec(
                "INSERT INTO account (id, xtb_number, name, type) VALUES (1, '111', 'Konto', 'STANDARD')",
                "INSERT INTO product (id, account_id, name, default_currency) VALUES (1, 1, 'My Trades', 'PLN')",
                "INSERT INTO instrument (id, ticker, name, category, isin, currency) VALUES (1, 'CSPX.UK', 'S&P 500', 'ETF', NULL, 'USD')",
                "INSERT INTO import_batch (id, account_id, file_name, file_sha256, report_type, as_of, imported_at, status)"
                        + " VALUES (1, 1, 'a.xlsx', 'abc', 'PLN', '2026-12-20', '2026-12-20T10:00:00Z', 'COMPLETED')",
                "INSERT INTO cash_operation (id, account_id, product_id, xtb_op_id, xtb_type, kind, occurred_at, amount, batch_id)"
                        + " VALUES (1, 1, 1, 'x1', 'Deposit', 'DEPOSIT', '2026-01-01T00:00:00Z', '100.00', 1)",
                "INSERT INTO position_lot (id, account_id, product_id, xtb_position_id, instrument_id, opened_at, volume, open_price, first_batch_id)"
                        + " VALUES (1, 1, 1, 'p1', 1, '2026-01-02T00:00:00Z', '1', '10', 1)",
                "INSERT INTO position_snapshot (id, batch_id, lot_id, as_of, volume, value_pln) VALUES (1, 1, 1, '2026-12-20', '1', '12')",
                "INSERT INTO cash_snapshot (batch_id, account_id, as_of, balance) VALUES (1, 1, '2026-12-20', '5.00')",
                "INSERT INTO fx_rate (pair, rate_date, rate, source) VALUES ('USDPLN', '2026-12-20', '3.60', 'REPORT')",
                "INSERT INTO scenario (id, name, start_mode, start_date, start_batch_id, params_json, created_at, updated_at)"
                        + " VALUES (1, 'S', 'PORTFOLIO', '2026-12-20', 1, '{}', '2026-12-20T10:00:00Z', '2026-12-20T10:00:00Z')",
                "INSERT INTO price_series (id, kind, instrument_id, currency, source, symbol, fetched_at)"
                        + " VALUES (1, 'PRICE', 1, 'USD', 'CSV', 'CSPX.L', '2026-12-20T10:00:00Z')",
                "INSERT INTO price_point (series_id, day, close, adj_close) VALUES (1, '2026-12-19', '500', '500')",
                "INSERT INTO instrument_symbol (instrument_id, source, symbol, verified_at) VALUES (1, 'YAHOO', 'CSPX.L', '2026-12-20T10:00:00Z')",
                "INSERT INTO expense_purchase (id, purchased_on, store, file_name, file_sha256, imported_at)"
                        + " VALUES (1, '2026-10-16', 'Sklep', 'a.csv', 'abc', '2026-10-16T10:00:00Z')",
                "INSERT INTO expense_item (id, purchase_id, position, name, category, unit_price, quantity, total)"
                        + " VALUES (1, 1, 1, 'Chleb', 'Jedzenie', '4.20', '1', '4.20')",
                "INSERT INTO app_setting (key, value) VALUES ('dashboard.layout', '{}')",
                "INSERT INTO app_setting (key, value) VALUES ('simulator.form', '{}')",
                "INSERT INTO app_setting (key, value) VALUES ('scenarios.cash', '{}')");
        Files.createDirectories(data.resolve("instrument-images"));
        Files.writeString(data.resolve("instrument-images").resolve("a.png"), "png");
    }

    private int count(String table) {
        return database.withConnection(connection -> {
            try (Statement statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
                rows.next();
                return rows.getInt(1);
            }
        });
    }

    private boolean hasSetting(String key) {
        return database.withConnection((Connection connection) -> {
            try (var statement = connection.prepareStatement("SELECT 1 FROM app_setting WHERE key = ?")) {
                statement.setString(1, key);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    private long safetyCopies() throws IOException {
        Path folder = data.resolve("backups-auto");
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        try (Stream<Path> list = Files.list(folder)) {
            return list.filter(path -> path.getFileName().toString().startsWith("before-clear-")).count();
        }
    }

    /** A second account with its own import, so removing one can be told apart from removing all. */
    private void seedSecondAccount() {
        exec(
                "INSERT INTO account (id, xtb_number, name, type) VALUES (2, '222', 'Drugie', 'IKE')",
                "INSERT INTO product (id, account_id, name, default_currency) VALUES (2, 2, 'IKE', 'PLN')",
                "INSERT INTO import_batch (id, account_id, file_name, file_sha256, report_type, as_of, imported_at, status)"
                        + " VALUES (2, 2, 'b.xlsx', 'def', 'PLN', '2026-12-20', '2026-12-20T10:00:00Z', 'COMPLETED')",
                "INSERT INTO cash_operation (id, account_id, product_id, xtb_op_id, xtb_type, kind, occurred_at, amount, batch_id)"
                        + " VALUES (2, 2, 2, 'x2', 'Deposit', 'DEPOSIT', '2026-01-01T00:00:00Z', '50.00', 2)",
                "INSERT INTO position_lot (id, account_id, product_id, xtb_position_id, instrument_id, opened_at, volume, open_price, first_batch_id)"
                        + " VALUES (2, 2, 2, 'p2', 1, '2026-01-02T00:00:00Z', '2', '10', 2)",
                "INSERT INTO position_snapshot (id, batch_id, lot_id, as_of, volume, value_pln) VALUES (2, 2, 2, '2026-12-20', '2', '24')",
                "INSERT INTO cash_snapshot (batch_id, account_id, as_of, balance) VALUES (2, 2, '2026-12-20', '7.00')",
                "INSERT INTO scenario (id, name, start_mode, start_date, start_batch_id, params_json, created_at, updated_at)"
                        + " VALUES (2, 'S2', 'PORTFOLIO', '2026-12-20', 2, '{}', '2026-12-20T10:00:00Z', '2026-12-20T10:00:00Z')",
                "INSERT INTO app_setting (key, value) VALUES ('plan.form', '{}')");
    }

    private Long startBatchOf(int scenarioId) {
        return database.withConnection((Connection connection) -> {
            try (var statement = connection.prepareStatement("SELECT start_batch_id FROM scenario WHERE id = ?")) {
                statement.setInt(1, scenarioId);
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    long value = rows.getLong(1);
                    return rows.wasNull() ? null : value;
                }
            }
        });
    }

    @Test
    void deletingOneAccountRemovesOnlyItsOwnData() throws IOException {
        seedSecondAccount();

        var result = service.deleteAccount(1, true);

        assertEquals("Konto", result.name());
        assertEquals(1, count("account"));
        for (String table : new String[] {"product", "import_batch", "cash_operation", "position_lot", "position_snapshot",
                "cash_snapshot"}) {
            assertEquals(1, count(table), table);
        }
        assertEquals(1, result.removed().get("account"));
        assertEquals(1, result.removed().get("position_snapshot"));
        // What is not tied to an account stays.
        assertEquals(1, count("instrument"));
        assertEquals(1, count("fx_rate"));
        assertEquals(1, count("price_point"));
        assertEquals(1, count("expense_purchase"));
        assertTrue(hasSetting("dashboard.layout"));
        // Scenarios stay; only the one that started from the removed import loses that link.
        assertEquals(2, count("scenario"));
        assertNull(startBatchOf(1));
        assertEquals(2L, startBatchOf(2));
        // Forms that remember accounts by number are dropped.
        assertFalse(hasSetting("simulator.form"));
        assertFalse(hasSetting("scenarios.cash"));
        assertFalse(hasSetting("plan.form"));
        assertEquals(1, safetyCopies());
        assertNotNull(result.safetyCopy());
    }

    @Test
    void deletingTheLastAccountEmptiesThePortfolioButKeepsTheInstrumentCards() {
        service.deleteAccount(1, false);

        for (String table : new String[] {"account", "product", "import_batch", "cash_operation", "position_lot",
                "position_snapshot", "cash_snapshot"}) {
            assertEquals(0, count(table), table);
        }
        assertEquals(1, count("instrument"));
    }

    @Test
    void anAccountCanBeImportedAgainAfterItWasDeleted() {
        service.deleteAccount(1, false);

        exec("INSERT INTO account (id, xtb_number, name, type) VALUES (3, '111', 'Konto', 'STANDARD')",
                "INSERT INTO import_batch (id, account_id, file_name, file_sha256, report_type, as_of, imported_at, status)"
                        + " VALUES (3, 3, 'a.xlsx', 'abc', 'PLN', '2026-12-20', '2026-12-20T10:00:00Z', 'COMPLETED')");

        assertEquals(1, count("account"));
        assertEquals(1, count("import_batch"));
    }

    @Test
    void deletingWithoutASafetyCopyWritesNone() throws IOException {
        var result = service.deleteAccount(1, false);

        assertNull(result.safetyCopy());
        assertEquals(0, safetyCopies());
    }

    @Test
    void deletingAnUnknownAccountChangesNothingAndWritesNoCopy() throws IOException {
        assertThrows(java.util.NoSuchElementException.class, () -> service.deleteAccount(99, true));

        assertEquals(1, count("account"));
        assertEquals(0, safetyCopies());
    }

    @Test
    void portfolioScopeRemovesImportedDataAndKeepsEverythingElse() throws IOException {
        var result = service.clear(Set.of(Scope.PORTFOLIO), true);

        for (String table : new String[] {"account", "product", "import_batch", "cash_operation", "position_lot",
                "position_snapshot", "cash_snapshot", "fx_rate"}) {
            assertEquals(0, count(table), table);
        }
        // Reference data and the user's own work stay.
        assertEquals(1, count("instrument"));
        assertEquals(1, count("price_point"));
        assertEquals(1, count("scenario"));
        assertTrue(hasSetting("dashboard.layout"));
        // Settings that point at removed accounts go; the scenario only loses its import link.
        assertFalse(hasSetting("simulator.form"));
        assertFalse(hasSetting("scenarios.cash"));
        assertEquals(1, result.removed().get("account"));
        assertEquals(1, result.removed().get("cash_operation"));
        assertEquals(1, count("scenario"));
    }

    @Test
    void marketScopeRemovesOnlyHistoricalPricesAndSymbols() {
        service.clear(Set.of(Scope.MARKET), true);

        assertEquals(0, count("price_series"));
        assertEquals(0, count("price_point"));
        assertEquals(0, count("instrument_symbol"));
        assertEquals(1, count("account"));
        assertEquals(1, count("cash_operation"));
        assertEquals(1, count("instrument"));
        assertEquals(1, count("scenario"));
    }

    @Test
    void expensesScopeRemovesOnlyTheImportedSpending() {
        var result = service.clear(Set.of(Scope.EXPENSES), true);

        assertEquals(0, count("expense_item"));
        assertEquals(0, count("expense_purchase"));
        assertEquals(1, result.removed().get("expense_item"));
        assertEquals(1, count("account"));
        assertEquals(1, count("scenario"));
        assertEquals(3, count("app_setting"));
    }

    @Test
    void otherScopesKeepTheImportedSpending() {
        service.clear(Set.of(Scope.PORTFOLIO, Scope.MARKET, Scope.SCENARIOS), true);

        assertEquals(1, count("expense_item"));
        assertEquals(1, count("expense_purchase"));
    }

    @Test
    void scenarioScopeRemovesOnlyScenarios() {
        service.clear(Set.of(Scope.SCENARIOS), true);

        assertEquals(0, count("scenario"));
        assertEquals(1, count("account"));
        assertEquals(1, count("price_point"));
        assertEquals(3, count("app_setting"));
    }

    @Test
    void everythingLeavesAFreshApplicationWithItsSchemaAndRemovesPictures() throws IOException {
        service.clear(Set.of(Scope.EVERYTHING), true);

        for (String table : new String[] {"account", "product", "instrument", "import_batch", "cash_operation",
                "position_lot", "position_snapshot", "cash_snapshot", "fx_rate", "scenario", "price_series",
                "price_point", "instrument_symbol", "app_setting", "expense_item", "expense_purchase"}) {
            assertEquals(0, count(table), table);
        }
        assertTrue(count("schema_migrations") > 0, "the schema version record must survive");
        try (Stream<Path> list = Files.list(data.resolve("instrument-images"))) {
            assertEquals(0, list.count());
        }
    }

    @Test
    void clearedDataCanBeImportedAgain() {
        service.clear(Set.of(Scope.EVERYTHING), true);

        // The same ids and unique keys are free again, so a re-import works like the first one.
        exec("INSERT INTO account (xtb_number, name, type) VALUES ('111', 'Konto', 'STANDARD')");
        assertEquals(1, count("account"));
    }

    @Test
    void safetyCopyIsWrittenFirstAndCanRestoreTheData() throws IOException {
        var result = service.clear(Set.of(Scope.EVERYTHING), true);

        assertNotNull(result.safetyCopy());
        Path copy = Path.of(result.safetyCopy());
        assertTrue(Files.size(copy) > 0);
        assertEquals(data.resolve("backups-auto").toAbsolutePath().normalize(), copy.getParent());
        var info = new BackupService(database, data, "0.1.0", CLOCK).inspect(copy);
        assertEquals(1, info.images(), "the copy still holds the data that was cleared");
    }

    @Test
    void withoutSafetyCopyNothingIsWritten() throws IOException {
        var result = service.clear(Set.of(Scope.MARKET), false);

        assertNull(result.safetyCopy());
        assertEquals(0, safetyCopies());
    }

    @Test
    void onlyTheNewestSafetyCopiesAreKept() throws IOException {
        Path folder = Files.createDirectories(data.resolve("backups-auto"));
        for (int day = 1; day <= 6; day++) {
            Files.writeString(folder.resolve("before-clear-2026010" + day + "-000000.zip"), "x");
        }
        // Folders left by a restore are not touched by this clean-up.
        Files.createDirectories(folder.resolve("before-restore-20260101-000000"));

        service.clear(Set.of(Scope.SCENARIOS), true);

        assertEquals(5, safetyCopies());
        assertFalse(Files.exists(folder.resolve("before-clear-20260101-000000.zip")), "the oldest is dropped");
        assertTrue(Files.isDirectory(folder.resolve("before-restore-20260101-000000")));
    }

    @Test
    void failedSafetyCopyStopsTheClear() throws IOException {
        // A file where the folder must be makes the copy impossible.
        Files.writeString(data.resolve("backups-auto"), "not a folder");

        var error = assertThrows(IllegalArgumentException.class, () -> service.clear(Set.of(Scope.EVERYTHING), true));

        assertTrue(error.getMessage().contains("niczego nie usunięto"));
        assertEquals(1, count("account"));
        assertEquals(1, count("instrument"));
    }

    @Test
    void nothingRequestedIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> service.clear(Set.of(), true));
        assertThrows(IllegalArgumentException.class, () -> service.clear(null, true));
        assertEquals(1, count("account"));
    }

    @Test
    void severalScopesCanBeCombined() {
        service.clear(EnumSet.of(Scope.MARKET, Scope.SCENARIOS), false);

        assertEquals(0, count("price_point"));
        assertEquals(0, count("scenario"));
        assertEquals(1, count("account"));
    }
}
