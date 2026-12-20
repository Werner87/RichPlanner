package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import pl.richplanner.domain.portfolio.ImportBatch;
import pl.richplanner.domain.portfolio.ImportStatus;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

/** Import history. A completed file (by SHA-256) can exist only once; failed attempts are kept for the record. */
public final class ImportBatchRepository {

    private static final RowMapper<ImportBatch> BATCH = row -> new ImportBatch(
            row.getLong("id"),
            row.getLong("account_id"),
            row.getString("file_name"),
            row.getString("file_sha256"),
            row.getString("report_type"),
            Instant.parse(row.getString("as_of")),
            Instant.parse(row.getString("imported_at")),
            ImportStatus.valueOf(row.getString("status")),
            row.getString("message"));

    public long insert(
            Connection connection,
            long accountId,
            String fileName,
            String sha256,
            String reportType,
            Instant asOf,
            Instant importedAt,
            ImportStatus status,
            String message) {
        return Jdbc.insert(connection,
                "INSERT INTO import_batch (account_id, file_name, file_sha256, report_type, as_of, imported_at, "
                        + "status, message) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                accountId, fileName, sha256, reportType, asOf, importedAt, status, message);
    }

    public boolean existsCompleted(Connection connection, String sha256) {
        return Jdbc.queryOne(connection,
                "SELECT 1 FROM import_batch WHERE file_sha256 = ? AND status = 'COMPLETED'",
                row -> row.getInt(1), sha256).isPresent();
    }

    /** Newest first. */
    public List<ImportBatch> findAll(Connection connection) {
        return Jdbc.query(connection, "SELECT * FROM import_batch ORDER BY imported_at DESC, id DESC", BATCH);
    }
}
