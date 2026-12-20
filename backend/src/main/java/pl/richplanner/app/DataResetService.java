package pl.richplanner.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import pl.richplanner.infra.db.Database;

/**
 * Clears data stored by the application, on the user's explicit request.
 *
 * <p>Before anything is deleted a safety backup is written to {@code backups-auto} (unless the caller
 * opts out), so a mistaken clear can be undone through the normal restore. The deletion itself is one
 * transaction: it either removes everything asked for or nothing.
 */
public final class DataResetService {

    /** What can be cleared. {@code EVERYTHING} leaves the application as after a fresh install. */
    public enum Scope {
        /** Accounts, imports, operations, positions, snapshots and report exchange rates. */
        PORTFOLIO,
        /** Downloaded or imported historical prices and remembered price symbols. */
        MARKET,
        /** Saved scenarios. */
        SCENARIOS,
        /** Everyday spending imported from receipts (CSV). */
        EXPENSES,
        /** All of the above plus instrument cards, pictures and every saved setting. */
        EVERYTHING
    }

    /**
     * @param cleared    scopes that were cleared
     * @param removed    rows removed, per table (only tables that had rows)
     * @param safetyCopy absolute path of the safety backup, or null when none was requested
     */
    public record Result(List<Scope> cleared, Map<String, Integer> removed, String safetyCopy) {}

    private static final String SAFETY_PREFIX = "before-clear-";

    private final Database database;
    private final BackupService backups;
    private final Path dataDir;
    private final Clock clock;

    public DataResetService(Database database, BackupService backups, Path dataDir, Clock clock) {
        this.database = database;
        this.backups = backups;
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.clock = clock;
    }

    public Result clear(Set<Scope> requested, boolean keepSafetyCopy) {
        if (requested == null || requested.isEmpty()) {
            throw new IllegalArgumentException("Nie wskazano, co wyczyścić.");
        }
        EnumSet<Scope> scopes = EnumSet.copyOf(requested);
        boolean everything = scopes.contains(Scope.EVERYTHING);

        String safety = keepSafetyCopy ? writeSafetyCopy() : null;

        Map<String, Integer> removed = new LinkedHashMap<>();
        database.runInTransaction(connection -> {
            // Children first: foreign keys are enforced.
            if (everything || scopes.contains(Scope.MARKET)) {
                delete(connection, removed, "price_point");
                delete(connection, removed, "price_series");
                delete(connection, removed, "instrument_symbol");
            }
            if (everything || scopes.contains(Scope.SCENARIOS)) {
                delete(connection, removed, "scenario");
            }
            if (everything || scopes.contains(Scope.EXPENSES)) {
                delete(connection, removed, "expense_item");
                delete(connection, removed, "expense_purchase");
            }
            if (everything || scopes.contains(Scope.PORTFOLIO)) {
                // Scenarios only remember which import they started from; they stay, without that link.
                update(connection, "UPDATE scenario SET start_batch_id = NULL WHERE start_batch_id IS NOT NULL");
                delete(connection, removed, "position_snapshot");
                delete(connection, removed, "cash_snapshot");
                delete(connection, removed, "cash_operation");
                delete(connection, removed, "position_lot");
                delete(connection, removed, "import_batch");
                delete(connection, removed, "product");
                delete(connection, removed, "account");
                delete(connection, removed, "fx_rate");
                // Settings that point at accounts of the removed portfolio.
                delete(connection, removed, "app_setting", "key IN ('simulator.form', 'scenarios.cash')");
            }
            if (everything) {
                delete(connection, removed, "instrument");
                delete(connection, removed, "app_setting");
            }
        });

        if (everything) {
            deletePictures();
        }
        compactDatabase();

        List<Scope> cleared = new ArrayList<>(scopes);
        return new Result(cleared, removed, safety);
    }

    // ---- safety copy ----

    private String writeSafetyCopy() {
        try {
            return backups.createSafetyCopy(SAFETY_PREFIX).toString();
        } catch (RuntimeException e) {
            // Nothing was deleted yet, so a failed copy stops the whole operation.
            throw new IllegalArgumentException("Nie udało się zapisać kopii awaryjnej, więc niczego nie usunięto: " + e.getMessage());
        }
    }

    // ---- deletion ----

    private static void delete(Connection connection, Map<String, Integer> removed, String table) throws SQLException {
        delete(connection, removed, table, null);
    }

    private static void delete(Connection connection, Map<String, Integer> removed, String table, String where)
            throws SQLException {
        String sql = "DELETE FROM " + table + (where == null ? "" : " WHERE " + where);
        try (Statement statement = connection.createStatement()) {
            int count = statement.executeUpdate(sql);
            if (count > 0) {
                removed.merge(table, count, Integer::sum);
            }
        }
    }

    private static void update(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        }
    }

    private void deletePictures() {
        Path images = dataDir.resolve("instrument-images");
        if (!Files.isDirectory(images)) {
            return;
        }
        try (Stream<Path> list = Files.list(images)) {
            for (Path file : (Iterable<Path>) list.filter(Files::isRegularFile)::iterator) {
                Files.deleteIfExists(file);
            }
        } catch (IOException ignored) {
            // a leftover picture is harmless: nothing refers to it any more
        }
    }

    /** Rewrites the file so deleted rows do not linger in free pages. Best effort. */
    private void compactDatabase() {
        try {
            database.withConnection(connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("VACUUM");
                }
                return null;
            });
        } catch (RuntimeException ignored) {
            // the data is already deleted; compaction is only tidiness
        }
    }
}
