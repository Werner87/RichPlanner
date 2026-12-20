package pl.richplanner.infra.repo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import pl.richplanner.domain.market.PricePoint;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

/** Downloaded or imported price history. A series is always replaced as a whole. */
public final class PriceRepository {

    /** {@code kind} is PRICE (an instrument's prices) or FX (the zloty price of one unit of a currency). */
    public record Series(
            long id,
            String kind,
            Long instrumentId,
            String currency,
            String quoteCurrency,
            String source,
            String symbol,
            Instant fetchedAt,
            LocalDate from,
            LocalDate to,
            int count) {}

    private static final String SELECT = "SELECT s.*, (SELECT MIN(day) FROM price_point p WHERE p.series_id = s.id) AS first_day, "
            + "(SELECT MAX(day) FROM price_point p WHERE p.series_id = s.id) AS last_day, "
            + "(SELECT COUNT(*) FROM price_point p WHERE p.series_id = s.id) AS points FROM price_series s ";

    private static final RowMapper<Series> SERIES = row -> new Series(
            row.getLong("id"),
            row.getString("kind"),
            Jdbc.nullableLong(row, "instrument_id"),
            row.getString("currency"),
            row.getString("quote_currency"),
            row.getString("source"),
            row.getString("symbol"),
            Instant.parse(row.getString("fetched_at")),
            row.getString("first_day") == null ? null : LocalDate.parse(row.getString("first_day")),
            row.getString("last_day") == null ? null : LocalDate.parse(row.getString("last_day")),
            row.getInt("points"));

    public List<Series> findAll(Connection connection) {
        return Jdbc.query(connection, SELECT + "ORDER BY s.kind, s.id", SERIES);
    }

    public Optional<Series> findById(Connection connection, long id) {
        return Jdbc.queryOne(connection, SELECT + "WHERE s.id = ?", SERIES, id);
    }

    public Optional<Series> findPrice(Connection connection, long instrumentId) {
        return Jdbc.queryOne(connection, SELECT + "WHERE s.kind = 'PRICE' AND s.instrument_id = ?", SERIES, instrumentId);
    }

    public Optional<Series> findFx(Connection connection, String currency, String quoteCurrency) {
        return Jdbc.queryOne(connection,
                SELECT + "WHERE s.kind = 'FX' AND s.currency = ? AND s.quote_currency = ?", SERIES, currency, quoteCurrency);
    }

    /** Replaces the instrument's price series (and its points) with the given one. */
    public long replacePrice(
            Connection connection, long instrumentId, String currency, String source, String symbol, Instant now,
            List<PricePoint> points) {
        Jdbc.update(connection, "DELETE FROM price_series WHERE kind = 'PRICE' AND instrument_id = ?", instrumentId);
        long id = Jdbc.insert(connection,
                "INSERT INTO price_series (kind, instrument_id, currency, quote_currency, source, symbol, fetched_at) "
                        + "VALUES ('PRICE', ?, ?, NULL, ?, ?, ?)",
                instrumentId, currency, source, symbol, now);
        insertPoints(connection, id, points);
        return id;
    }

    public long replaceFx(
            Connection connection, String currency, String quoteCurrency, String source, String symbol, Instant now,
            List<PricePoint> points) {
        Jdbc.update(connection, "DELETE FROM price_series WHERE kind = 'FX' AND currency = ? AND quote_currency = ?",
                currency, quoteCurrency);
        long id = Jdbc.insert(connection,
                "INSERT INTO price_series (kind, instrument_id, currency, quote_currency, source, symbol, fetched_at) "
                        + "VALUES ('FX', NULL, ?, ?, ?, ?, ?)",
                currency, quoteCurrency, source, symbol, now);
        insertPoints(connection, id, points);
        return id;
    }

    public List<PricePoint> points(Connection connection, long seriesId) {
        return Jdbc.query(connection, "SELECT day, close, adj_close FROM price_point WHERE series_id = ? ORDER BY day",
                row -> new PricePoint(LocalDate.parse(row.getString("day")), new BigDecimal(row.getString("close")),
                        new BigDecimal(row.getString("adj_close"))),
                seriesId);
    }

    public void delete(Connection connection, long seriesId) {
        Jdbc.update(connection, "DELETE FROM price_series WHERE id = ?", seriesId);
    }

    private static void insertPoints(Connection connection, long seriesId, List<PricePoint> points) {
        for (PricePoint point : points) {
            Jdbc.update(connection, "INSERT INTO price_point (series_id, day, close, adj_close) VALUES (?, ?, ?, ?)",
                    seriesId, point.day(), point.close().toPlainString(), point.adjClose().toPlainString());
        }
    }
}