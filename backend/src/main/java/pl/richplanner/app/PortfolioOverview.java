package pl.richplanner.app;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import pl.richplanner.domain.portfolio.AccountType;

/**
 * The real portfolio as of the latest import of each account. Nothing here is simulated or reconstructed:
 * every value comes from a report. Amounts are in PLN, the currency XTB values these accounts in.
 *
 * <p>Profit is gross: value minus paid-in capital, before any tax. Ratios are fractions rounded to 6 decimals
 * (0.123456 = 12.3456%) and are null when capital is not positive.
 */
public record PortfolioOverview(Totals totals, List<AccountView> accounts) {

    /**
     * @param capital            external deposits minus withdrawals, counted once
     * @param transfersImbalance sum of transfers between accounts; should be zero when every account's
     *                           report is imported, otherwise a report of the other account is missing
     * @param oldestAsOf         the oldest valuation date among accounts; null when nothing is imported
     */
    public record Totals(
            BigDecimal positionsValue,
            BigDecimal cash,
            BigDecimal netWorth,
            BigDecimal capital,
            BigDecimal profit,
            BigDecimal profitRatio,
            BigDecimal transfersImbalance,
            Instant oldestAsOf) {}

    /**
     * @param transfersNet money moved in (positive) or out (negative) of this account to other accounts;
     *                     moves between its own products cancel out
     * @param capital      deposits minus withdrawals plus {@code transfersNet}: what this account received
     */
    public record AccountView(
            long id,
            String xtbNumber,
            String name,
            AccountType type,
            Instant asOf,
            BigDecimal cash,
            BigDecimal positionsValue,
            BigDecimal netWorth,
            BigDecimal deposits,
            BigDecimal withdrawals,
            BigDecimal transfersNet,
            BigDecimal capital,
            BigDecimal profit,
            BigDecimal profitRatio,
            List<ProductView> products,
            List<HoldingView> holdings) {}

    public record ProductView(long id, String name, String defaultCurrency) {}

    /**
     * One instrument within an account, summed over its lots.
     *
     * @param share the part of the account's positions value
     */
    public record HoldingView(
            long instrumentId,
            String ticker,
            String name,
            String currency,
            String isin,
            BigDecimal volume,
            BigDecimal value,
            BigDecimal netProfit,
            BigDecimal currentPrice,
            BigDecimal share) {}
}
