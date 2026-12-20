package pl.richplanner.infra.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Applies versioned SQL scripts from {@code /db/migration/} in order, each in its own transaction.
 * New scripts are appended to {@link #SCRIPTS}; applied scripts must never be edited.
 * A database newer than the application is refused instead of being silently downgraded.
 */
public final class Migrator {

    /** Ordered migration scripts, named {@code V<version>__<description>.sql}. */
    private static final List<String> SCRIPTS = List.of("V1__initial_schema.sql", "V2__instrument_card.sql", "V3__market_data.sql", "V4__market_symbols.sql", "V5__expenses.sql");

    private static final String LOCATION = "/db/migration/";

    private Migrator() {}

    /** @return the schema version after migrating */
    public static int migrate(Database database) {
        database.withConnection(connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS schema_migrations ("
                        + "version INTEGER PRIMARY KEY, description TEXT NOT NULL, applied_at TEXT NOT NULL)");
            }
            return null;
        });

        int current = database.withConnection(Migrator::currentVersion);
        int latest = versionOf(SCRIPTS.get(SCRIPTS.size() - 1));
        if (current > latest) {
            throw new IllegalStateException("Database schema version " + current
                    + " is newer than this application supports (" + latest + ")");
        }

        for (String script : SCRIPTS) {
            int version = versionOf(script);
            if (version <= current) {
                continue;
            }
            List<String> statements = splitStatements(load(script));
            String description = descriptionOf(script);
            database.runInTransaction(connection -> {
                for (String sql : statements) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute(sql);
                    }
                }
                Jdbc.update(connection,
                        "INSERT INTO schema_migrations (version, description, applied_at) VALUES (?, ?, ?)",
                        version, description, Instant.now());
            });
        }
        return database.withConnection(Migrator::currentVersion);
    }

    public static int currentVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_migrations")) {
            rows.next();
            return rows.getInt(1);
        }
    }

    /** Splits a script into statements on {@code ;}, dropping {@code --} comment lines. */
    static List<String> splitStatements(String script) {
        StringBuilder withoutComments = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (!line.strip().startsWith("--")) {
                withoutComments.append(line).append('\n');
            }
        }
        List<String> statements = new ArrayList<>();
        for (String part : withoutComments.toString().split(";")) {
            String statement = part.strip();
            if (!statement.isEmpty()) {
                statements.add(statement);
            }
        }
        return statements;
    }

    private static String load(String script) {
        try (InputStream in = Migrator.class.getResourceAsStream(LOCATION + script)) {
            if (in == null) {
                throw new IllegalStateException("Missing migration script: " + script);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("Cannot read migration script " + script, e);
        }
    }

    private static int versionOf(String script) {
        return Integer.parseInt(script.substring(1, script.indexOf("__")));
    }

    private static String descriptionOf(String script) {
        return script.substring(script.indexOf("__") + 2, script.length() - ".sql".length()).replace('_', ' ');
    }
}
