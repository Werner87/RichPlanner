package pl.richplanner.infra.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Entry point to the local SQLite database. Opens short-lived connections with foreign keys
 * enforced; there is no pool because the application is single-user.
 */
public final class Database {

    private final String url;

    private Database(String url) {
        this.url = url;
    }

    /** Opens (creating if needed) the database file and brings its schema up to date. */
    public static Database open(Path file) {
        Path absolute = file.toAbsolutePath();
        try {
            Files.createDirectories(absolute.getParent());
        } catch (IOException e) {
            throw new DataAccessException("Cannot create database directory: " + absolute.getParent(), e);
        }
        Database database = new Database("jdbc:sqlite:" + absolute);
        Migrator.migrate(database);
        return database;
    }

    /** Runs read or single-statement work on a fresh auto-commit connection. */
    public <T> T withConnection(SqlFunction<Connection, T> work) {
        try (Connection connection = connection()) {
            return work.apply(connection);
        } catch (SQLException e) {
            throw new DataAccessException("Database error: " + e.getMessage(), e);
        }
    }

    /**
     * Runs the work in one transaction: commit on success, rollback on any exception so that
     * a failure never leaves partial changes behind.
     */
    public <T> T inTransaction(SqlFunction<Connection, T> work) {
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(connection);
                if (e instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new DataAccessException("Database error: " + e.getMessage(), e);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Database error: " + e.getMessage(), e);
        }
    }

    /** Same as {@link #inTransaction} for work without a result. */
    public void runInTransaction(SqlConsumer<Connection> work) {
        inTransaction(connection -> {
            work.accept(connection);
            return null;
        });
    }

    private Connection connection() throws SQLException {
        Connection connection = DriverManager.getConnection(url);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA busy_timeout = 5000");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
        return connection;
    }

    private static void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // the original failure is more useful than a rollback failure
        }
    }
}
