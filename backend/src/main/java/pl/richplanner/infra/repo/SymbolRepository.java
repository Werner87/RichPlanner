package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;
import pl.richplanner.infra.db.Jdbc;

/** Remembers which price-source symbol worked for which instrument. */
public final class SymbolRepository {

    public Map<Long, String> remembered(Connection connection, String source) {
        return Jdbc.query(connection, "SELECT instrument_id, symbol FROM instrument_symbol WHERE source = ?",
                        row -> Map.entry(row.getLong("instrument_id"), row.getString("symbol")), source)
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public void remember(Connection connection, long instrumentId, String source, String symbol, Instant now) {
        Jdbc.update(connection, "DELETE FROM instrument_symbol WHERE instrument_id = ?", instrumentId);
        Jdbc.update(connection, "INSERT INTO instrument_symbol (instrument_id, source, symbol, verified_at) VALUES (?, ?, ?, ?)",
                instrumentId, source, symbol, now);
    }
}