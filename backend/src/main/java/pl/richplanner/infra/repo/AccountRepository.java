package pl.richplanner.infra.repo;

import java.sql.Connection;
import java.util.List;
import java.util.Optional;
import pl.richplanner.domain.portfolio.Account;
import pl.richplanner.domain.portfolio.AccountType;
import pl.richplanner.domain.portfolio.Product;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.db.RowMapper;

/** Accounts and their products. Methods take a {@link Connection} so callers control the transaction. */
public final class AccountRepository {

    private static final RowMapper<Account> ACCOUNT = row -> new Account(
            row.getLong("id"),
            row.getString("xtb_number"),
            row.getString("name"),
            AccountType.valueOf(row.getString("type")));

    private static final RowMapper<Product> PRODUCT = row -> new Product(
            row.getLong("id"),
            row.getLong("account_id"),
            row.getString("name"),
            row.getString("default_currency"));

    public Account insert(Connection connection, String xtbNumber, String name, AccountType type) {
        long id = Jdbc.insert(connection,
                "INSERT INTO account (xtb_number, name, type) VALUES (?, ?, ?)", xtbNumber, name, type);
        return new Account(id, xtbNumber, name, type);
    }

    public Optional<Account> findByXtbNumber(Connection connection, String xtbNumber) {
        return Jdbc.queryOne(connection, "SELECT * FROM account WHERE xtb_number = ?", ACCOUNT, xtbNumber);
    }

    public List<Account> findAll(Connection connection) {
        return Jdbc.query(connection, "SELECT * FROM account ORDER BY id", ACCOUNT);
    }

    public Product insertProduct(Connection connection, long accountId, String name, String defaultCurrency) {
        long id = Jdbc.insert(connection,
                "INSERT INTO product (account_id, name, default_currency) VALUES (?, ?, ?)",
                accountId, name, defaultCurrency);
        return new Product(id, accountId, name, defaultCurrency);
    }

    public Optional<Product> findProduct(Connection connection, long accountId, String name) {
        return Jdbc.queryOne(connection,
                "SELECT * FROM product WHERE account_id = ? AND name = ?", PRODUCT, accountId, name);
    }

    public List<Product> findProducts(Connection connection, long accountId) {
        return Jdbc.query(connection, "SELECT * FROM product WHERE account_id = ? ORDER BY id", PRODUCT, accountId);
    }
}
