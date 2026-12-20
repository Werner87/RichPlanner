package pl.richplanner.infra.repo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.util.Optional;
import pl.richplanner.domain.report.ParsedCashOperation;
import pl.richplanner.infra.db.Jdbc;

public final class CashOperationRepository {

    /** What is already stored for an operation ID, used to detect duplicates and conflicting data. */
    public record Stored(long id, BigDecimal amount, Instant occurredAt) {}

    public Optional<Stored> find(Connection connection, long accountId, String xtbOpId) {
        return Jdbc.queryOne(connection,
                "SELECT id, amount, occurred_at FROM cash_operation WHERE account_id = ? AND xtb_op_id = ?",
                row -> new Stored(
                        row.getLong("id"),
                        new BigDecimal(row.getString("amount")),
                        Instant.parse(row.getString("occurred_at"))),
                accountId, xtbOpId);
    }

    public void insert(
            Connection connection,
            long accountId,
            long productId,
            Long instrumentId,
            ParsedCashOperation operation,
            long batchId) {
        Jdbc.insert(connection,
                "INSERT INTO cash_operation (account_id, product_id, xtb_op_id, xtb_type, kind, occurred_at, amount, "
                        + "instrument_id, position_ref, comment, batch_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                accountId, productId, operation.xtbId(), operation.xtbType(), operation.kind(), operation.time(),
                operation.amount(), instrumentId, operation.positionId(), operation.comment(), batchId);
    }
}
