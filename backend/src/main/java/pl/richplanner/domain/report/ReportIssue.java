package pl.richplanner.domain.report;

/**
 * A problem found while reading or checking a report. Any ERROR blocks the import; WARNINGs are
 * shown in the preview.
 *
 * @param location sheet and row, e.g. "Cash Operations, wiersz 12"
 */
public record ReportIssue(Severity severity, String location, String message) {

    public enum Severity {
        ERROR,
        WARNING
    }

    public static ReportIssue error(String location, String message) {
        return new ReportIssue(Severity.ERROR, location, message);
    }

    public static ReportIssue warning(String location, String message) {
        return new ReportIssue(Severity.WARNING, location, message);
    }
}
