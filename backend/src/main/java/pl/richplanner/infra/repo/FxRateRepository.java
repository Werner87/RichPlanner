package pl.richplanner.infra.repo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.Optional;
import pl.richplanner.domain.portfolio.FxRate;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

/** Locally stored exchange rates. Nothing is ever fetched from the network. */
public final class FxRateRepository {

    private static final RowMapper<FxRate> FX_RATE = row -> new FxRate(
            row.getString("pair"),
            LocalDate.parse(row.getString("rate_date")),
            new BigDecimal(row.getString("rate")),
            row.getString("source"));

    /** Inserts the rate, replacing an existing one with the same pair, date and source. */
    public void save(Connection connection, FxRate rate) {
        Jdbc.update(connection,
                "INSERT INTO fx_rate (pair, rate_date, rate, source) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (pair, rate_date, source) DO UPDATE SET rate = excluded.rate",
                rate.pair(), rate.rateDate(), rate.rate(), rate.source());
    }

    /** Most recent rate dated on or before {@code date}; on the same date the latest inserted wins. */
    public Optional<FxRate> latestOnOrBefore(Connection connection, String pair, LocalDate date) {
        return Jdbc.queryOne(connection,
                "SELECT * FROM fx_rate WHERE pair = ? AND rate_date <= ? "
                        + "ORDER BY rate_date DESC, id DESC LIMIT 1",
                FX_RATE, pair, date);
    }
}
