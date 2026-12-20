package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.util.Optional;
import pl.richplanner.infra.db.Jdbc;

/** Simple key-value application settings (theme, dashboard layout, default currencies, ...). */
public final class SettingsRepository {

    public Optional<String> get(Connection connection, String key) {
        return Jdbc.queryOne(connection, "SELECT value FROM app_setting WHERE key = ?",
                row -> row.getString("value"), key);
    }

    public void put(Connection connection, String key, String value) {
        Jdbc.update(connection,
                "INSERT INTO app_setting (key, value) VALUES (?, ?) "
                        + "ON CONFLICT (key) DO UPDATE SET value = excluded.value",
                key, value);
    }
}
