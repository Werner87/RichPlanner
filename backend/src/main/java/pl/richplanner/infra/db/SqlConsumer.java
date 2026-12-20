package pl.richplanner.infra.db;

import java.sql.SQLException;

@FunctionalInterface
public interface SqlConsumer<A> {
    void accept(A argument) throws SQLException;
}
