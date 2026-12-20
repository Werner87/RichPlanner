package pl.richplanner.infra.db;

import java.sql.SQLException;

@FunctionalInterface
public interface SqlFunction<A, R> {
    R apply(A argument) throws SQLException;
}
