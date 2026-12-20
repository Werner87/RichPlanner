package pl.richplanner.infra.db;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Tiny JDBC helper. Storage conventions: money as exact decimal text, dates and instants as ISO-8601
 * text, enums by name. SQLite has no decimal type, so text keeps {@link BigDecimal} values exact.
 */
public final class Jdbc {

    private Jdbc() {}

    /** Executes an INSERT and returns the generated row id. */
    public static long insert(Connection connection, String sql, Object... params) {
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(statement, params);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new DataAccessException("No generated key returned for: " + sql);
                }
                return keys.getLong(1);
            }
        } catch (SQLException e) {
            throw new DataAccessException("Insert failed: " + e.getMessage(), e);
        }
    }

    /** Executes an UPDATE, DELETE or other statement and returns the affected row count. */
    public static int update(Connection connection, String sql, Object... params) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Update failed: " + e.getMessage(), e);
        }
    }

    public static <T> List<T> query(Connection connection, String sql, RowMapper<T> mapper, Object... params) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet rows = statement.executeQuery()) {
                List<T> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(mapper.map(rows));
                }
                return result;
            }
        } catch (SQLException e) {
            throw new DataAccessException("Query failed: " + e.getMessage(), e);
        }
    }

    public static <T> Optional<T> queryOne(Connection connection, String sql, RowMapper<T> mapper, Object... params) {
        List<T> rows = query(connection, sql, mapper, params);
        if (rows.size() > 1) {
            throw new DataAccessException("Expected at most one row but got " + rows.size() + " for: " + sql);
        }
        return rows.stream().findFirst();
    }

    /** Reads a nullable BIGINT column. */
    public static Long nullableLong(ResultSet row, String column) throws SQLException {
        long value = row.getLong(column);
        return row.wasNull() ? null : value;
    }

    /** Reads a nullable money column stored as text. */
    public static BigDecimal nullableDecimal(ResultSet row, String column) throws SQLException {
        String text = row.getString(column);
        return text == null ? null : new BigDecimal(text);
    }

    private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            int index = i + 1;
            switch (params[i]) {
                case null -> statement.setNull(index, Types.NULL);
                case BigDecimal value -> statement.setString(index, value.toPlainString());
                case LocalDate value -> statement.setString(index, value.toString());
                case Instant value -> statement.setString(index, value.toString());
                case Enum<?> value -> statement.setString(index, value.name());
                case String value -> statement.setString(index, value);
                case Long value -> statement.setLong(index, value);
                case Integer value -> statement.setInt(index, value);
                default -> throw new IllegalArgumentException(
                        "Unsupported parameter type: " + params[i].getClass().getName());
            }
        }
    }
}
