package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.MarketDataService.BacktestRequest;
import pl.richplanner.app.MarketDataService.CsvRequest;
import pl.richplanner.app.MarketDataService.DownloadRequest;
import pl.richplanner.app.MarketDataService.FxRequest;
import pl.richplanner.domain.market.PricePoint;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.market.NetworkGate;
import pl.richplanner.infra.market.NetworkUnavailableException;
import pl.richplanner.infra.market.PriceFetcher;
import pl.richplanner.infra.market.YahooClient;
import pl.richplanner.infra.repo.InstrumentRepository;

class MarketDataServiceTest {

    @TempDir
    Path dir;

    private Database db;
    private NetworkGate gate;
    private final List<String> requested = new ArrayList<>();
    private boolean offline;
    private MarketDataService service;
    private long instrumentId;

    private static List<PricePoint> months(String start, int count, double first, double step) {
        List<PricePoint> points = new ArrayList<>();
        LocalDate day = LocalDate.parse(start);
        for (int i = 0; i < count; i++) {
            BigDecimal price = BigDecimal.valueOf(first + step * i);
            points.add(new PricePoint(day.plusMonths(i), price, price));
        }
        return points;
    }

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        Clock clock = Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);
        gate = new NetworkGate(clock);
        PriceFetcher fake = symbol -> {
            requested.add(symbol);
            if (offline) {
                throw new NetworkUnavailableException("Brak połączenia z internetem.", null);
            }
            assertEquals(NetworkGate.State.OPEN, gate.status().state(), "download runs with the gate open");
            if (symbol.endsWith("=X")) {
                return new YahooClient.Download(symbol, "PLN", months("2019-12-01", 30, 4.0, 0.0));
            }
            return new YahooClient.Download(symbol, "USD", months("2020-01-01", 24, 100, 10));
        };
        service = new MarketDataService(db, gate, fake, clock);
        instrumentId = db.inTransaction(c -> new InstrumentRepository().insert(c, "ISAC.UK", "MSCI ACWI", "ETF", null, "USD").id());
    }

    @Test
    void suggestsYahooSymbolsFromXtbTickers() {
        assertEquals("ISAC.L", MarketDataService.suggestSymbol("ISAC.UK"));
        assertEquals("AAPL", MarketDataService.suggestSymbol("AAPL.US"));
        assertEquals("VWCE.DE", MarketDataService.suggestSymbol("VWCE.DE"));
        assertEquals("CDR.WA", MarketDataService.suggestSymbol("CDR.PL"));
        assertEquals("BTC", MarketDataService.suggestSymbol("BTC"));
    }

    @Test
    void downloadsPricesAndTheExchangeRateThenClosesTheGate() {
        var series = service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "ISAC.L"));

        assertEquals(List.of("ISAC.L", "USDPLN=X"), requested);
        assertEquals("USD", series.currency());
        assertEquals(24, series.count());
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        var overview = service.overview();
        assertEquals(2, overview.series().size());
        assertEquals("ISAC.L", overview.instruments().get(0).suggestedSymbol());
        assertEquals(NetworkGate.State.CLOSED, overview.network().state());
    }

    @Test
    void failsClearlyOfflineAndKeepsTheOldData() {
        service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "ISAC.L"));
        offline = true;

        var failure = assertThrows(NetworkUnavailableException.class,
                () -> service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "ISAC.L")));

        assertTrue(failure.getMessage().contains("internet"));
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        assertEquals(2, service.overview().series().size());
    }

    @Test
    void refusesUnknownSourcesSymbolsAndInstruments() {
        assertThrows(IllegalArgumentException.class, () -> service.downloadPrices(new DownloadRequest(instrumentId, "STOOQ", "X")));
        assertThrows(IllegalArgumentException.class, () -> service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "a b")));
        assertThrows(NoSuchElementException.class, () -> service.downloadPrices(new DownloadRequest(999, "YAHOO", "SPY")));
        assertThrows(IllegalArgumentException.class, () -> service.downloadFx(new FxRequest("PLN")));
        assertThrows(IllegalArgumentException.class, () -> service.downloadFx(new FxRequest("dolar")));
        assertTrue(requested.isEmpty(), "nothing was requested from the network");
    }

    @Test
    void backtestsOnStoredDataWithoutTheNetwork() {
        service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "ISAC.L"));
        requested.clear();
        offline = true;

        var response = service.backtest(new BacktestRequest(instrumentId, null, null,
                new BigDecimal("1000"), BigDecimal.ZERO, new BigDecimal("0.19"), BigDecimal.ZERO));

        assertTrue(requested.isEmpty());
        assertEquals("ISAC.UK", response.instrument());
        assertEquals("USD", response.price().currency());
        assertEquals("PLN", "PLN");
        assertEquals(0, new BigDecimal("1000").compareTo(response.result().totalInvested()));
        // 100 -> 330 over 23 months at a constant 4.0 PLN per dollar: 1000 buys 10 units, worth 3300 PLN... in dollars 330*4/(100*4)
        assertEquals(0, new BigDecimal("3300").compareTo(response.result().finalValue()));
        assertEquals(0, new BigDecimal("437").compareTo(response.result().tax()));
        assertTrue(response.notes().stream().anyMatch(n -> n.contains("Yahoo")));
        var stats = service.stats(instrumentId);
        assertTrue(stats.inZloty().cagr().signum() > 0);
        assertEquals(24, stats.inOwnCurrency().observations());
    }

    @Test
    void importsCsvPricesAndAnExchangeRateFromFiles() throws Exception {
        Path prices = dir.resolve("isac.csv");
        Files.writeString(prices, "Date,Close\n2024-01-02,10\n2024-02-01,12\n2024-03-01,15\n");
        Path fx = dir.resolve("usdpln.csv");
        Files.writeString(fx, "Date,Close\n2023-12-01,4\n2024-02-15,5\n");

        var needsFx = service.importCsv(new CsvRequest(instrumentId, "usd", prices));
        assertEquals("CSV", needsFx.source());
        var missing = assertThrows(IllegalArgumentException.class, () -> service.backtest(
                new BacktestRequest(instrumentId, null, null, new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        assertTrue(missing.getMessage().contains("USD/PLN"));

        service.importCsv(new CsvRequest(null, "USD", fx));
        var response = service.backtest(new BacktestRequest(instrumentId, null, null,
                new BigDecimal("100"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));

        // 2024-01-02 and 2024-02-01 use 4.0, 2024-03-01 uses 5.0: bought at 40, ends at 15*5 = 75.
        assertEquals(0, new BigDecimal("187.50").compareTo(response.result().finalValue()));
        assertThrows(IllegalArgumentException.class, () -> service.importCsv(new CsvRequest(null, "PLN", fx)));
        assertThrows(IllegalArgumentException.class, () -> service.importCsv(new CsvRequest(instrumentId, "USD", dir.resolve("brak.csv"))));
    }

    @Test
    void deletingAPriceSeriesLeavesRealDataAlone() {
        var series = service.downloadPrices(new DownloadRequest(instrumentId, "YAHOO", "ISAC.L"));

        service.deleteSeries(series.id());

        assertEquals(1, service.overview().series().size());
        assertEquals(1, service.overview().instruments().size());
        assertThrows(NoSuchElementException.class, () -> service.deleteSeries(series.id()));
        assertThrows(IllegalArgumentException.class, () -> service.stats(instrumentId));
    }
}