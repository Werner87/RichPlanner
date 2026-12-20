package pl.richplanner.domain.portfolio;

import java.time.Instant;

/**
 * One import attempt of one report file.
 *
 * @param asOf    the moment the imported data describes (report generation time)
 * @param message failure reason, null for completed imports
 */
public record ImportBatch(
        long id,
        long accountId,
        String fileName,
        String sha256,
        String reportType,
        Instant asOf,
        Instant importedAt,
        ImportStatus status,
        String message) {}
