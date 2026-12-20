package pl.richplanner.app;

import java.util.List;
import pl.richplanner.domain.report.ReportIssue;

/** Outcome of a committed import. */
public record ImportResult(
        long batchId,
        int operationsAdded,
        int operationsSkipped,
        int lotsUpserted,
        int snapshotsAdded,
        List<ReportIssue> warnings) {}
