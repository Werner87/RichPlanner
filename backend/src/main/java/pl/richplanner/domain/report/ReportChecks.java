package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import pl.richplanner.domain.Rounding;

/**
 * Integrity checks on parsed data: do the report's own totals agree with the rows we read? A mismatch
 * on cash is an ERROR (we may have misread or lost rows); mismatches on valuation are WARNINGs.
 */
public final class ReportChecks {

    private static final BigDecimal MONEY_TOLERANCE = new BigDecimal("0.01");
    private static final BigDecimal VALUATION_TOLERANCE = new BigDecimal("0.05");
    private static final BigDecimal VOLUME_TOLERANCE = new BigDecimal("0.0001");

    private ReportChecks() {}

    public static List<ReportIssue> run(
            List<ParsedCashOperation> cash,
            BigDecimal cashTotal,
            List<ParsedClosedPosition> closed,
            BigDecimal closedProfitTotal,
            OpenPositionsSnapshot open) {
        List<ReportIssue> issues = new ArrayList<>();
        checkCash(cash, cashTotal, issues);
        checkClosed(closed, closedProfitTotal, issues);
        checkOpen(open, issues);
        return issues;
    }

    private static void checkCash(List<ParsedCashOperation> cash, BigDecimal total, List<ReportIssue> issues) {
        if (total == null) {
            issues.add(ReportIssue.warning("Cash Operations", "Brak wiersza Total, nie można sprawdzić salda gotówki."));
            return;
        }
        BigDecimal sum = cash.stream().map(ParsedCashOperation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (differs(sum, total, MONEY_TOLERANCE)) {
            issues.add(ReportIssue.error("Cash Operations",
                    "Suma operacji (" + Rounding.money(sum) + ") różni się od wiersza Total (" + total
                            + "). Raport może być niekompletny."));
        }
    }

    private static void checkClosed(List<ParsedClosedPosition> closed, BigDecimal total, List<ReportIssue> issues) {
        if (total == null) {
            return;
        }
        BigDecimal sum = closed.stream().map(ParsedClosedPosition::profitLoss).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (differs(sum, total, new BigDecimal("0.02"))) {
            issues.add(ReportIssue.warning("Closed Positions",
                    "Suma zysków (" + Rounding.money(sum) + ") różni się od wiersza Profit/loss (" + total + ")."));
        }
    }

    private static void checkOpen(OpenPositionsSnapshot open, List<ReportIssue> issues) {
        Map<String, BigDecimal> positionValue = new LinkedHashMap<>();
        Map<String, BigDecimal> positionVolume = new LinkedHashMap<>();
        for (OpenPositionsSnapshot.OpenPosition position : open.positions()) {
            String key = position.product() + " / " + position.ticker();
            positionValue.merge(key, position.value(), BigDecimal::add);
            positionVolume.merge(key, position.volume(), BigDecimal::add);
        }
        Map<String, BigDecimal> productValue = new LinkedHashMap<>();
        for (OpenPositionsSnapshot.InstrumentAggregate aggregate : open.aggregates()) {
            String key = aggregate.product() + " / " + aggregate.ticker();
            if (differs(positionValue.getOrDefault(key, BigDecimal.ZERO), aggregate.value(), new BigDecimal("0.02"))
                    || differs(positionVolume.getOrDefault(key, BigDecimal.ZERO), aggregate.volume(),
                            VOLUME_TOLERANCE)) {
                issues.add(ReportIssue.warning("Open Positions",
                        "Pozycje " + key + " nie sumują się do wiersza zbiorczego instrumentu."));
            }
            productValue.merge(aggregate.product(), aggregate.value(), BigDecimal::add);
        }
        for (OpenPositionsSnapshot.ProductMetric metric : open.summary()) {
            if (!"open position value".equalsIgnoreCase(metric.metric())) {
                continue;
            }
            BigDecimal sum = productValue.getOrDefault(metric.product(), BigDecimal.ZERO);
            if (differs(sum, metric.amount(), VALUATION_TOLERANCE)) {
                issues.add(ReportIssue.warning("Open Positions",
                        "Wartość pozycji produktu " + metric.product() + " (" + Rounding.money(sum)
                                + ") różni się od podsumowania (" + metric.amount() + ")."));
            }
        }
    }

    private static boolean differs(BigDecimal a, BigDecimal b, BigDecimal tolerance) {
        return a.subtract(b).abs().compareTo(tolerance) > 0;
    }
}
