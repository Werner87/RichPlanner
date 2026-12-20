package pl.richplanner.infra.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MigratorTest {

    @TempDir
    Path dir;

    @Test
    void createsAllTablesAtLatestVersion() {
        Database db = Database.open(dir.resolve("t.db"));

        assertEquals(5, db.withConnection(Migrator::currentVersion));
        List<String> tables = db.withConnection(c -> Jdbc.<String>query(
                c, "SELECT name FROM sqlite_master WHERE type = 'table'", row -> row.getString(1)));
        assertTrue(tables.containsAll(List.of(
                "account", "product", "instrument", "import_batch", "cash_operation", "position_lot",
                "position_snapshot", "cash_snapshot", "fx_rate", "scenario", "app_setting", "schema_migrations",
                "expense_purchase", "expense_item")));
    }

    @Test
    void reopeningDoesNotReapplyMigrations() {
        Path file = dir.resolve("t.db");
        Database.open(file);
        Database db = Database.open(file);

        int applied = db.withConnection(c -> Jdbc.<Integer>query(
                c, "SELECT COUNT(*) FROM schema_migrations", row -> row.getInt(1)).get(0));
        assertEquals(5, applied);
    }

    @Test
    void refusesDatabaseNewerThanApplication() {
        Path file = dir.resolve("t.db");
        Database db = Database.open(file);
        db.runInTransaction(c -> Jdbc.update(c,
                "INSERT INTO schema_migrations (version, description, applied_at) VALUES (?, ?, ?)",
                99, "from the future", Instant.now()));

        assertThrows(IllegalStateException.class, () -> Database.open(file));
    }

    @Test
    void splitsScriptIntoStatementsIgnoringComments() {
        List<String> statements = Migrator.splitStatements(
                "-- header\nCREATE TABLE a (x INT);\n\n-- note\nCREATE TABLE b (y INT);\n");

        assertEquals(List.of("CREATE TABLE a (x INT)", "CREATE TABLE b (y INT)"), statements);
    }
}
