package pl.richplanner.app;

import java.util.List;
import pl.richplanner.domain.report.ParsedReport;
import pl.richplanner.domain.report.ReportIssue;

/**
 * What an import of one file would do, computed without changing anything.
 *
 * @param reportLabel         label taken from the file name prefix, e.g. "PLN" or "IKE"
 * @param alreadyImported     the same file (by SHA-256) was imported before
 * @param accountKnown        the account already exists in the local database
 * @param newOperations       cash operations that would be added
 * @param duplicateOperations cash operations already stored (skipped)
 * @param issues              everything from the parser plus checks against stored data
 */
public record FilePreview(
        String fileName,
        String sha256,
        String reportLabel,
        ParsedReport report,
        boolean alreadyImported,
        boolean accountKnown,
        int newOperations,
        int duplicateOperations,
        List<ReportIssue> issues) {

    public FilePreview {
        issues = List.copyOf(issues);
    }

    public boolean hasErrors() {
        return issues.stream().anyMatch(issue -> issue.severity() == ReportIssue.Severity.ERROR);
    }

    /** Products (sub-accounts) mentioned in the report, so the user can choose a currency for each. */
    public java.util.Set<String> productNames() {
        return ImportService.productNames(report);
    }

    public boolean canImport() {
        return !hasErrors();
    }
}
