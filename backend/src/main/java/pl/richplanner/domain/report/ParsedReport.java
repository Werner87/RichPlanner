package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Everything read from one XTB report file. Importing is allowed only when {@link #hasErrors()} is false.
 *
 * @param accountNumber     account the report belongs to (taken from Cash Operations)
 * @param cashTotal         the "Total" row of Cash Operations: the account's cash balance, if present
 * @param closedProfitTotal the "Profit/loss" row of Closed Positions, if present
 */
public record ParsedReport(
        String fileName,
        String accountNumber,
        Instant dateFrom,
        Instant dateTo,
        List<ParsedCashOperation> cashOperations,
        BigDecimal cashTotal,
        List<ParsedClosedPosition> closedPositions,
        BigDecimal closedProfitTotal,
        OpenPositionsSnapshot openPositions,
        List<ReportIssue> issues) {

    public ParsedReport {
        cashOperations = List.copyOf(cashOperations);
        closedPositions = List.copyOf(closedPositions);
        issues = List.copyOf(issues);
    }

    public boolean hasErrors() {
        return issues.stream().anyMatch(issue -> issue.severity() == ReportIssue.Severity.ERROR);
    }
}
