package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import pl.richplanner.domain.scenario.Scenario;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.infra.db.DataAccessException;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

/** Scenarios are stored apart from real portfolio data and can be changed freely. */
public final class ScenarioRepository {

    private static final RowMapper<Scenario> SCENARIO = row -> new Scenario(
            row.getLong("id"),
            row.getString("name"),
            row.getString("description"),
            StartMode.valueOf(row.getString("start_mode")),
            LocalDate.parse(row.getString("start_date")),
            Jdbc.nullableLong(row, "start_batch_id"),
            row.getString("params_json"),
            Instant.parse(row.getString("created_at")),
            Instant.parse(row.getString("updated_at")));

    public Scenario create(
            Connection connection,
            String name,
            String description,
            StartMode startMode,
            LocalDate startDate,
            Long startBatchId,
            String paramsJson,
            Instant now) {
        long id = Jdbc.insert(connection,
                "INSERT INTO scenario (name, description, start_mode, start_date, start_batch_id, params_json, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                name, description, startMode, startDate, startBatchId, paramsJson, now, now);
        return new Scenario(id, name, description, startMode, startDate, startBatchId, paramsJson, now, now);
    }

    public Scenario update(Connection connection, Scenario scenario, Instant now) {
        int changed = Jdbc.update(connection,
                "UPDATE scenario SET name = ?, description = ?, start_mode = ?, start_date = ?, "
                        + "start_batch_id = ?, params_json = ?, updated_at = ? WHERE id = ?",
                scenario.name(), scenario.description(), scenario.startMode(), scenario.startDate(),
                scenario.startBatchId(), scenario.paramsJson(), now, scenario.id());
        if (changed == 0) {
            throw new DataAccessException("Scenario not found: " + scenario.id());
        }
        return new Scenario(scenario.id(), scenario.name(), scenario.description(), scenario.startMode(),
                scenario.startDate(), scenario.startBatchId(), scenario.paramsJson(), scenario.createdAt(), now);
    }

    public void delete(Connection connection, long id) {
        Jdbc.update(connection, "DELETE FROM scenario WHERE id = ?", id);
    }

    /** Creates an independent copy under a new name. */
    public Scenario copy(Connection connection, long id, String newName, Instant now) {
        Scenario source = findById(connection, id)
                .orElseThrow(() -> new DataAccessException("Scenario not found: " + id));
        return create(connection, newName, source.description(), source.startMode(), source.startDate(),
                source.startBatchId(), source.paramsJson(), now);
    }

    public Optional<Scenario> findById(Connection connection, long id) {
        return Jdbc.queryOne(connection, "SELECT * FROM scenario WHERE id = ?", SCENARIO, id);
    }

    public List<Scenario> findAll(Connection connection) {
        return Jdbc.query(connection, "SELECT * FROM scenario ORDER BY created_at, id", SCENARIO);
    }
}
