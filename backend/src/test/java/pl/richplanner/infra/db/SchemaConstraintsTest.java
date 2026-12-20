package pl.richplanner.infra.db;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.sql.Connection;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Verifies that the schema itself protects against duplicate imports and orphaned rows. */
class SchemaConstraintsTest {

    @TempDir
    Path dir;

    private Database db;

    @BeforeEach
    void openDatabase() {
        db = Database.open(dir.resolve("t.db"));
    }

    private static long insertAccount(Connection c) {
        return Jdbc.insert(c, "INSERT INTO account (xtb_number, name, type) VALUES (?, ?, ?)", "1", "Main", "STANDARD");
    }

    private static long insertBatch(Connection c, long accountId, String sha, String status) {
        return Jdbc.insert(c,
                "INSERT INTO import_batch (account_id, file_name, file_sha256, report_type, as_of, imported_at, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                accountId, "f.xlsx", sha, "PLN", Instant.now(), Instant.now(), status);
    }

    private static void insertCashOperation(Connection c, long accountId, long productId, long batchId, String opId) {
        Jdbc.insert(c,
                "INSERT INTO cash_operation (account_id, product_id, xtb_op_id, xtb_type, kind, occurred_at, amount, "
                        + "batch_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                accountId, productId, opId, "Deposit", "EXTERNAL_DEPOSIT", Instant.now(), "100.00", batchId);
    }

    @Test
    void foreignKeysAreEnforced() {
        assertThrows(DataAccessException.class, () -> db.runInTransaction(c -> Jdbc.insert(c,
                "INSERT INTO product (account_id, name, default_currency) VALUES (?, ?, ?)", 999L, "X", "PLN")));
    }

    @Test
    void sameXtbOperationCannotBeStoredTwice() {
        assertThrows(DataAccessException.class, () -> db.runInTransaction(c -> {
            long accountId = insertAccount(c);
            long productId = Jdbc.insert(c,
                    "INSERT INTO product (account_id, name, default_currency) VALUES (?, ?, ?)",
                    accountId, "My Trades", "PLN");
            long batchId = insertBatch(c, accountId, "aaa", "COMPLETED");
            insertCashOperation(c, accountId, productId, batchId, "1576323143");
            insertCashOperation(c, accountId, productId, batchId, "1576323143");
        }));
    }

    @Test
    void completedFileCannotBeImportedTwiceButFailedOneCanBeRetried() {
        long accountId = db.inTransaction(c -> insertAccount(c));
        db.runInTransaction(c -> insertBatch(c, accountId, "same", "FAILED"));
        assertDoesNotThrow(() -> db.runInTransaction(c -> insertBatch(c, accountId, "same", "COMPLETED")));

        assertThrows(DataAccessException.class,
                () -> db.runInTransaction(c -> insertBatch(c, accountId, "same", "COMPLETED")));
    }

    @Test
    void failedTransactionLeavesNothingBehind() {
        assertThrows(IllegalStateException.class, () -> db.runInTransaction(c -> {
            insertAccount(c);
            throw new IllegalStateException("boom");
        }));

        long accounts = db.withConnection(c -> Jdbc.<Long>query(
                c, "SELECT COUNT(*) FROM account", row -> row.getLong(1)).get(0));
        org.junit.jupiter.api.Assertions.assertEquals(0L, accounts);
    }
}
