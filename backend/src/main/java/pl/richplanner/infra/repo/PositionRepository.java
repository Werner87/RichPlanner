package pl.richplanner.infra.repo;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Instant;
import pl.richplanner.infra.db.Jdbc;

/** Position lots and the valuation snapshots taken at each import. */
public final class PositionRepository {

    /**
     * Inserts the lot, or on a later import updates only its volumes (they change when part of the
     * position is closed). Opening data never changes.
     *
     * @return the lot id
     */
    public long upsertLot(
            Connection connection,
            long accountId,
            long productId,
            String xtbPositionId,
            long instrumentId,
            Instant openedAt,
            BigDecimal volume,
            BigDecimal openPrice,
            BigDecimal closedVolume,
            long batchId) {
        Jdbc.update(connection,
                "INSERT INTO position_lot (account_id, product_id, xtb_position_id, instrument_id, opened_at, volume, "
                        + "open_price, closed_volume, first_batch_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (account_id, xtb_position_id) DO UPDATE SET "
                        + "volume = excluded.volume, closed_volume = excluded.closed_volume",
                accountId, productId, xtbPositionId, instrumentId, openedAt, volume, openPrice, closedVolume, batchId);
        return Jdbc.queryOne(connection,
                "SELECT id FROM position_lot WHERE account_id = ? AND xtb_position_id = ?",
                row -> row.getLong(1), accountId, xtbPositionId).orElseThrow();
    }

    public void insertSnapshot(
            Connection connection,
            long batchId,
            long lotId,
            Instant asOf,
            BigDecimal volume,
            BigDecimal valuePln,
            BigDecimal currentPrice,
            BigDecimal impliedFx,
            BigDecimal netProfit) {
        Jdbc.insert(connection,
                "INSERT INTO position_snapshot (batch_id, lot_id, as_of, volume, value_pln, current_price, implied_fx, "
                        + "net_profit) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                batchId, lotId, asOf, volume, valuePln, currentPrice, impliedFx, netProfit);
    }

    public void insertCashSnapshot(
            Connection connection, long batchId, long accountId, Instant asOf, BigDecimal balance) {
        Jdbc.insert(connection,
                "INSERT INTO cash_snapshot (batch_id, account_id, as_of, balance) VALUES (?, ?, ?, ?)",
                batchId, accountId, asOf, balance);
    }
}
