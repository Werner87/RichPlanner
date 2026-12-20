package pl.richplanner.app;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import pl.richplanner.app.PortfolioOverview.AccountView;
import pl.richplanner.app.PortfolioOverview.HoldingView;
import pl.richplanner.app.PortfolioOverview.ProductView;
import pl.richplanner.app.PortfolioOverview.Totals;
import pl.richplanner.domain.portfolio.Account;
import pl.richplanner.domain.report.OperationKind;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.repo.AccountRepository;

/**
 * Read model of the real portfolio. It only reads stored report data, so it can never change the
 * portfolio and is independent of any simulation.
 */
public final class PortfolioService {

    private static final int RATIO_SCALE = 6;

    private final Database database;
    private final AccountRepository accounts = new AccountRepository();

    public PortfolioService(Database database) {
        this.database = database;
    }

    public PortfolioOverview overview() {
        return database.withConnection(this::build);
    }

    public PortfolioHistory history() {
        return database.withConnection(connection -> {
            List<PortfolioHistory.AccountSeries> series = new ArrayList<>();
            for (Account account : accounts.findAll(connection)) {
                List<Latest> batches = Jdbc.query(connection,
                        "SELECT id, as_of FROM import_batch WHERE account_id = ? AND status = 'COMPLETED' "
                                + "ORDER BY as_of, id",
                        row -> new Latest(row.getLong("id"), Instant.parse(row.getString("as_of"))), account.id());
                List<PortfolioHistory.Point> points = new ArrayList<>();
                for (Latest batch : batches) {
                    BigDecimal positions = Jdbc.query(connection,
                                    "SELECT value_pln FROM position_snapshot WHERE batch_id = ?",
                                    row -> new BigDecimal(row.getString(1)), batch.id())
                            .stream().reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal cash = Jdbc.queryOne(connection,
                                    "SELECT balance FROM cash_snapshot WHERE batch_id = ? AND account_id = ?",
                                    row -> new BigDecimal(row.getString(1)), batch.id(), account.id())
                            .orElse(BigDecimal.ZERO);
                    points.add(new PortfolioHistory.Point(batch.asOf(), positions, cash, positions.add(cash)));
                }
                series.add(new PortfolioHistory.AccountSeries(account.id(), account.name(), points));
            }
            return new PortfolioHistory(series);
        });
    }

    /** Cumulative capital and invested amounts per account, from the stored cash operations. */
    public CapitalHistory capitalHistory() {
        return database.withConnection(connection -> {
            List<CapitalHistory.AccountCapital> result = new ArrayList<>();
            for (Account account : accounts.findAll(connection)) {
                record Operation(Instant time, OperationKind kind, BigDecimal amount) {}
                List<Operation> operations = Jdbc.query(connection,
                        "SELECT occurred_at, kind, amount FROM cash_operation WHERE account_id = ? "
                                + "ORDER BY occurred_at, id",
                        row -> new Operation(Instant.parse(row.getString("occurred_at")),
                                OperationKind.valueOf(row.getString("kind")), new BigDecimal(row.getString("amount"))),
                        account.id());

                BigDecimal capital = BigDecimal.ZERO;
                BigDecimal transfers = BigDecimal.ZERO;
                BigDecimal invested = BigDecimal.ZERO;
                List<CapitalHistory.Point> points = new ArrayList<>();
                LocalDate day = null;
                for (Operation operation : operations) {
                    LocalDate date = operation.time().atZone(java.time.ZoneOffset.UTC).toLocalDate();
                    if (day != null && !date.equals(day)) {
                        points.add(new CapitalHistory.Point(day, capital, transfers, invested));
                    }
                    day = date;
                    switch (operation.kind()) {
                        case EXTERNAL_DEPOSIT, EXTERNAL_WITHDRAWAL -> capital = capital.add(operation.amount());
                        case INTERNAL_TRANSFER -> transfers = transfers.add(operation.amount());
                        // a purchase has a negative amount, a sale a positive one
                        case BUY, SELL -> invested = invested.subtract(operation.amount());
                        default -> { }
                    }
                }
                if (day != null) {
                    points.add(new CapitalHistory.Point(day, capital, transfers, invested));
                }
                result.add(new CapitalHistory.AccountCapital(account.id(), account.name(), points));
            }
            return new CapitalHistory(result);
        });
    }

    private PortfolioOverview build(Connection connection) {
        List<AccountView> views = new ArrayList<>();
        for (Account account : accounts.findAll(connection)) {
            views.add(accountView(connection, account));
        }

        BigDecimal positions = sum(views, AccountView::positionsValue);
        BigDecimal cash = sum(views, AccountView::cash);
        BigDecimal netWorth = positions.add(cash);
        BigDecimal capital = sum(views, view -> view.deposits().subtract(view.withdrawals()));
        BigDecimal profit = netWorth.subtract(capital);
        Instant oldest = views.stream().map(AccountView::asOf).filter(java.util.Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);

        Totals totals = new Totals(positions, cash, netWorth, capital, profit, ratio(profit, capital),
                sum(views, AccountView::transfersNet), oldest);
        return new PortfolioOverview(totals, views);
    }

    private AccountView accountView(Connection connection, Account account) {
        long accountId = account.id();
        Optional<Latest> latest = Jdbc.queryOne(connection,
                "SELECT id, as_of FROM import_batch WHERE account_id = ? AND status = 'COMPLETED' "
                        + "ORDER BY as_of DESC, id DESC LIMIT 1",
                row -> new Latest(row.getLong("id"), Instant.parse(row.getString("as_of"))), accountId);

        BigDecimal cash = latest.flatMap(batch -> Jdbc.queryOne(connection,
                        "SELECT balance FROM cash_snapshot WHERE batch_id = ? AND account_id = ?",
                        row -> new BigDecimal(row.getString(1)), batch.id(), accountId))
                .orElse(BigDecimal.ZERO);
        List<HoldingView> holdings = latest.map(batch -> holdings(connection, batch.id())).orElse(List.of());
        BigDecimal positions = holdings.stream().map(HoldingView::value).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal netWorth = positions.add(cash);

        BigDecimal deposits = flow(connection, accountId, OperationKind.EXTERNAL_DEPOSIT);
        BigDecimal withdrawals = flow(connection, accountId, OperationKind.EXTERNAL_WITHDRAWAL).abs();
        BigDecimal transfers = flow(connection, accountId, OperationKind.INTERNAL_TRANSFER);
        BigDecimal capital = deposits.subtract(withdrawals).add(transfers);
        BigDecimal profit = netWorth.subtract(capital);

        List<ProductView> products = accounts.findProducts(connection, accountId).stream()
                .map(product -> new ProductView(product.id(), product.name(), product.defaultCurrency()))
                .toList();

        return new AccountView(accountId, account.xtbNumber(), account.name(), account.type(),
                latest.map(Latest::asOf).orElse(null), cash, positions, netWorth, deposits, withdrawals, transfers,
                capital, profit, ratio(profit, capital), products, withShares(holdings, positions));
    }

    private record Latest(long id, Instant asOf) {}

    private record Row(
            long instrumentId, String ticker, String name, String currency, String isin,
            BigDecimal volume, BigDecimal value, BigDecimal netProfit, BigDecimal price) {}

    /** Lots of the same instrument in one account are merged into one holding. */
    private List<HoldingView> holdings(Connection connection, long batchId) {
        List<Row> rows = Jdbc.query(connection,
                "SELECT i.id AS instrument_id, i.ticker, i.name, i.currency, i.isin, "
                        + "s.volume, s.value_pln, s.net_profit, s.current_price "
                        + "FROM position_snapshot s JOIN position_lot l ON l.id = s.lot_id "
                        + "JOIN instrument i ON i.id = l.instrument_id WHERE s.batch_id = ?",
                row -> new Row(row.getLong("instrument_id"), row.getString("ticker"), row.getString("name"),
                        row.getString("currency"), row.getString("isin"), new BigDecimal(row.getString("volume")),
                        new BigDecimal(row.getString("value_pln")), Jdbc.nullableDecimal(row, "net_profit"),
                        Jdbc.nullableDecimal(row, "current_price")),
                batchId);

        Map<Long, HoldingView> merged = new LinkedHashMap<>();
        for (Row row : rows) {
            merged.merge(row.instrumentId(),
                    new HoldingView(row.instrumentId(), row.ticker(), row.name(), row.currency(), row.isin(),
                            row.volume(), row.value(), row.netProfit(), row.price(), null),
                    (a, b) -> new HoldingView(a.instrumentId(), a.ticker(), a.name(), a.currency(), a.isin(),
                            a.volume().add(b.volume()), a.value().add(b.value()), addNullable(a.netProfit(), b.netProfit()),
                            a.currentPrice() != null ? a.currentPrice() : b.currentPrice(), null));
        }
        return merged.values().stream().sorted(Comparator.comparing(HoldingView::value).reversed()).toList();
    }

    private static List<HoldingView> withShares(List<HoldingView> holdings, BigDecimal total) {
        return holdings.stream()
                .map(h -> new HoldingView(h.instrumentId(), h.ticker(), h.name(), h.currency(), h.isin(), h.volume(),
                        h.value(), h.netProfit(), h.currentPrice(), ratio(h.value(), total)))
                .toList();
    }

    private BigDecimal flow(Connection connection, long accountId, OperationKind kind) {
        return Jdbc.query(connection, "SELECT amount FROM cash_operation WHERE account_id = ? AND kind = ?",
                        row -> new BigDecimal(row.getString(1)), accountId, kind.name())
                .stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal sum(List<AccountView> views, java.util.function.Function<AccountView, BigDecimal> field) {
        return views.stream().map(field).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal addNullable(BigDecimal a, BigDecimal b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a.add(b);
    }

    /** value / base as a fraction, or null when the base is not positive. */
    private static BigDecimal ratio(BigDecimal value, BigDecimal base) {
        if (base.signum() <= 0) {
            return null;
        }
        return value.divide(base, RATIO_SCALE, RoundingMode.HALF_UP);
    }
}
