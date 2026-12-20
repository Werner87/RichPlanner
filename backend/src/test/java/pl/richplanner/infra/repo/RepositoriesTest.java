package pl.richplanner.infra.repo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.domain.portfolio.AccountType;
import pl.richplanner.domain.portfolio.FxRate;
import pl.richplanner.domain.scenario.StartMode;
import pl.richplanner.infra.db.DataAccessException;
import pl.richplanner.infra.db.Database;

class RepositoriesTest {

    private static final Instant T1 = Instant.parse("2026-12-20T12:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-21T12:00:00Z");

    @TempDir
    Path dir;

    private Database db;
    private final AccountRepository accounts = new AccountRepository();
    private final InstrumentRepository instruments = new InstrumentRepository();
    private final SettingsRepository settings = new SettingsRepository();
    private final FxRateRepository fxRates = new FxRateRepository();
    private final ScenarioRepository scenarios = new ScenarioRepository();

    @BeforeEach
    void openDatabase() {
        db = Database.open(dir.resolve("t.db"));
    }

    @Test
    void storesAccountsAndProducts() {
        db.runInTransaction(c -> {
            var ike = accounts.insert(c, "10000002", "IKE", AccountType.IKE);
            var product = accounts.insertProduct(c, ike.id(), "IKE", "USD");

            assertEquals(ike, accounts.findByXtbNumber(c, "10000002").orElseThrow());
            assertEquals(product, accounts.findProduct(c, ike.id(), "IKE").orElseThrow());

            assertEquals("USD", accounts.findProducts(c, ike.id()).get(0).defaultCurrency());
            assertTrue(accounts.findByXtbNumber(c, "000").isEmpty());
        });
    }

    @Test
    void rejectsDuplicateAccountNumber() {
        assertThrows(DataAccessException.class, () -> db.runInTransaction(c -> {
            accounts.insert(c, "1", "A", AccountType.STANDARD);
            accounts.insert(c, "1", "B", AccountType.STANDARD);
        }));
    }

    @Test
    void storesInstrumentsWithOptionalIsinAndCurrency() {
        db.runInTransaction(c -> {
            var instrument = instruments.insert(c, "ISAC.UK", "MSCI ACWI", "ETF", null, null);
            assertNull(instruments.findByTicker(c, "ISAC.UK").orElseThrow().isin());

            instruments.update(c, new pl.richplanner.domain.portfolio.Instrument(
                    instrument.id(), instrument.ticker(), instrument.name(), instrument.category(),
                    "IE00B6R52259", "USD", pl.richplanner.domain.portfolio.DistributionPolicy.ACCUMULATING,
                    pl.richplanner.domain.portfolio.Replication.PHYSICAL, new BigDecimal("0.0020"), null, "moje ETF"));

            var loaded = instruments.findByTicker(c, "ISAC.UK").orElseThrow();
            assertEquals("IE00B6R52259", loaded.isin());
            assertEquals("USD", loaded.currency());
            assertEquals(pl.richplanner.domain.portfolio.DistributionPolicy.ACCUMULATING, loaded.distributionPolicy());
            assertEquals(pl.richplanner.domain.portfolio.Replication.PHYSICAL, loaded.replication());
            assertEquals(new BigDecimal("0.0020"), loaded.ter());
            assertEquals("moje ETF", loaded.notes());
            assertEquals(1, instruments.findAll(c).size());
        });
    }

    @Test
    void settingsAreOverwrittenByKey() {
        db.runInTransaction(c -> {
            assertTrue(settings.get(c, "theme").isEmpty());
            settings.put(c, "theme", "dark");
            settings.put(c, "theme", "light");
            assertEquals("light", settings.get(c, "theme").orElseThrow());
        });
    }

    @Test
    void fxRateLookupReturnsLatestOnOrBeforeDateAndKeepsExactDecimals() {
        db.runInTransaction(c -> {
            fxRates.save(c, new FxRate("USDPLN", LocalDate.of(2026, 12, 1), new BigDecimal("3.9000"), "MANUAL"));
            fxRates.save(c, new FxRate("USDPLN", LocalDate.of(2026, 12, 15), new BigDecimal("4.128712"), "IMPLIED"));

            var found = fxRates.latestOnOrBefore(c, "USDPLN", LocalDate.of(2026, 12, 20)).orElseThrow();
            assertEquals(new BigDecimal("4.128712"), found.rate());
            assertEquals("IMPLIED", found.source());

            assertEquals(new BigDecimal("3.9000"),
                    fxRates.latestOnOrBefore(c, "USDPLN", LocalDate.of(2026, 12, 10)).orElseThrow().rate());
            assertTrue(fxRates.latestOnOrBefore(c, "USDPLN", LocalDate.of(2026, 11, 1)).isEmpty());
        });
    }

    @Test
    void scenariosCanBeCreatedEditedCopiedAndDeletedIndependently() {
        db.runInTransaction(c -> {
            var original = scenarios.create(c, "Plan", "bazowy", StartMode.MANUAL,
                    LocalDate.of(2026, 12, 20), null, "{\"monthly\":3500}", T1);

            var copy = scenarios.copy(c, original.id(), "Plan (kopia)", T2);
            assertEquals("{\"monthly\":3500}", copy.paramsJson());

            var edited = new pl.richplanner.domain.scenario.Scenario(copy.id(), copy.name(), copy.description(),
                    copy.startMode(), copy.startDate(), copy.startBatchId(), "{\"monthly\":4500}",
                    copy.createdAt(), copy.updatedAt());
            scenarios.update(c, edited, T2);

            assertEquals("{\"monthly\":3500}", scenarios.findById(c, original.id()).orElseThrow().paramsJson());
            assertEquals("{\"monthly\":4500}", scenarios.findById(c, copy.id()).orElseThrow().paramsJson());
            assertEquals(T2, scenarios.findById(c, copy.id()).orElseThrow().updatedAt());
            assertEquals(2, scenarios.findAll(c).size());

            scenarios.delete(c, copy.id());
            assertEquals(1, scenarios.findAll(c).size());
        });
    }
}
