package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;
import pl.richplanner.domain.portfolio.DistributionPolicy;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.domain.portfolio.Replication;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

public final class InstrumentRepository {

    private static final RowMapper<Instrument> INSTRUMENT = row -> {
        String policy = row.getString("distribution_policy");
        String replication = row.getString("replication");
        return new Instrument(
                row.getLong("id"),
                row.getString("ticker"),
                row.getString("name"),
                row.getString("category"),
                row.getString("isin"),
                row.getString("currency"),
                policy == null ? null : DistributionPolicy.valueOf(policy),
                replication == null ? null : Replication.valueOf(replication),
                Jdbc.nullableDecimal(row, "ter"),
                row.getString("image_path"),
                row.getString("notes"));
    };

    /** Creates an instrument from report data; the card fields start empty. */
    public Instrument insert(
            Connection connection, String ticker, String name, String category, String isin, String currency) {
        long id = Jdbc.insert(connection,
                "INSERT INTO instrument (ticker, name, category, isin, currency) VALUES (?, ?, ?, ?, ?)",
                ticker, name, category, isin, currency);
        return new Instrument(id, ticker, name, category, isin, currency, null, null, null, null, null);
    }

    public Optional<Instrument> findById(Connection connection, long id) {
        return Jdbc.queryOne(connection, "SELECT * FROM instrument WHERE id = ?", INSTRUMENT, id);
    }

    public Optional<Instrument> findByTicker(Connection connection, String ticker) {
        return Jdbc.queryOne(connection, "SELECT * FROM instrument WHERE ticker = ?", INSTRUMENT, ticker);
    }

    public List<Instrument> findAll(Connection connection) {
        return Jdbc.query(connection, "SELECT * FROM instrument ORDER BY ticker", INSTRUMENT);
    }

    /** Saves the user-maintained fields (ISIN, currency and the card). Ticker, name and category come from reports. */
    public void update(Connection connection, Instrument instrument) {
        Jdbc.update(connection,
                "UPDATE instrument SET isin = ?, currency = ?, distribution_policy = ?, replication = ?, ter = ?, "
                        + "image_path = ?, notes = ? WHERE id = ?",
                instrument.isin(), instrument.currency(), instrument.distributionPolicy(), instrument.replication(),
                instrument.ter(), instrument.imagePath(), instrument.notes(), instrument.id());
    }

    public void updateImage(Connection connection, long id, String imagePath) {
        Jdbc.update(connection, "UPDATE instrument SET image_path = ? WHERE id = ?", imagePath, id);
    }
}
