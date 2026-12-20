package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.MarketDataService.DownloadRequest;
import pl.richplanner.app.MarketDataService.SearchRequest;
import pl.richplanner.domain.market.PricePoint;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.market.NetworkGate;
import pl.richplanner.infra.market.PriceFetcher;
import pl.richplanner.infra.market.SymbolNotFoundException;
import pl.richplanner.infra.market.YahooClient;
import pl.richplanner.infra.repo.InstrumentRepository;

/** Finding the right Yahoo symbol and remembering the one that worked. */
class MarketSymbolTest {

    /** A stand-in for Yahoo that knows a few symbols, with their currencies, and a canned search. */
    private static final class FakeYahoo implements PriceFetcher {
        final Map<String, String> known = new java.util.HashMap<>();
        final List<String> fetched = new ArrayList<>();
        List<Candidate> searchResults = List.of();
        String lastQuery;
        NetworkGate gate;

        @Override
        public YahooClient.Download fetchDaily(String symbol) {
            assertEquals(NetworkGate.State.OPEN, gate.status().state());
            fetched.add(symbol);
            String currency = known.get(symbol);
            if (currency == null) {
                throw new SymbolNotFoundException("Nie znaleziono symbolu " + symbol);
            }
            List<PricePoint> points = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                BigDecimal price = BigDecimal.valueOf(10 + i);
                points.add(new PricePoint(LocalDate.parse("2024-01-01").plusMonths(i), price, price));
            }
            return new YahooClient.Download(symbol, currency, points);
        }

        @Override
        public List<Candidate> search(String query) {
            assertEquals(NetworkGate.State.OPEN, gate.status().state());
            lastQuery = query;
            return searchResults;
        }
    }

    @TempDir
    Path dir;

    private final FakeYahoo yahoo = new FakeYahoo();
    private NetworkGate gate;
    private Database db;
    private MarketDataService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        Clock clock = Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);
        gate = new NetworkGate(clock);
        yahoo.gate = gate;
        yahoo.known.put("USDPLN=X", "PLN");
        service = new MarketDataService(db, gate, yahoo, clock);
    }

    private long instrument(String ticker, String isin, String currency) {
        return db.inTransaction(c -> new InstrumentRepository().insert(c, ticker, "Test " + ticker, "ETF", isin, currency).id());
    }

    @Test
    void mapsTheTickersOfTheCurrentHoldingsToYahooSymbols() {
        assertEquals("CDR.WA", MarketDataService.suggestSymbol("CDR.PL"));
        assertEquals("CSPX.L", MarketDataService.suggestSymbol("CSPX.UK"));
        assertEquals("ISAC.L", MarketDataService.suggestSymbol("ISAC.UK"));
        assertEquals(List.of("ISAC.L"), MarketDataService.alternativeSymbols("ISAC.UK"));
        assertEquals(List.of(), MarketDataService.alternativeSymbols("BTC"));
    }

    @Test
    void fallsBackToTheUsualSpellingWhenTheTypedSymbolIsUnknownAndRemembersTheWorkingOne() {
        long id = instrument("ISAC.UK", null, "USD");
        yahoo.known.put("ISAC.L", "USD");

        var series = service.downloadPrices(new DownloadRequest(id, "YAHOO", "ISAC.UK"));

        assertEquals("ISAC.L", series.symbol());
        assertEquals(List.of("ISAC.UK", "ISAC.L", "USDPLN=X"), yahoo.fetched);
        var row = service.overview().instruments().get(0);
        assertEquals("ISAC.L", row.suggestedSymbol());
        assertTrue(row.remembered());
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
    }

    @Test
    void searchesByIsinAndAcceptsOnlyAListingInTheInstrumentsCurrency() {
        long id = instrument("XYZ.UK", "IE00B4L5Y983", "USD");
        yahoo.known.put("XYZ1.L", "GBP");
        yahoo.known.put("XYZ.AS", "USD");
        yahoo.searchResults = List.of(
                new PriceFetcher.Candidate("XYZ1.L", "Fund GBP line", "London", "ETF"),
                new PriceFetcher.Candidate("XYZ.AS", "Fund USD line", "Amsterdam", "ETF"));

        var series = service.downloadPrices(new DownloadRequest(id, "YAHOO", "XYZ.L"));

        assertEquals("IE00B4L5Y983", yahoo.lastQuery);
        assertEquals("XYZ.AS", series.symbol());
        assertEquals("USD", series.currency());
        assertTrue(service.overview().instruments().get(0).remembered());
    }

    @Test
    void reportsWhatWasTriedAndSavesNothingWhenNoSymbolWorks() {
        long id = instrument("NOPE.UK", null, "USD");
        yahoo.searchResults = List.of(new PriceFetcher.Candidate("NOPE.XX", "Unknown", "Nowhere", "ETF"));

        var failure = assertThrows(SymbolNotFoundException.class,
                () -> service.downloadPrices(new DownloadRequest(id, "YAHOO", "NOPE.UK")));

        assertTrue(failure.getMessage().contains("NOPE.UK"));
        assertTrue(failure.getMessage().contains("NOPE.L"));
        assertTrue(failure.getMessage().contains("NOPE.XX"));
        assertEquals("NOPE", yahoo.lastQuery, "without an ISIN the ticker without its suffix is searched");
        assertTrue(service.overview().series().isEmpty());
        assertFalse(service.overview().instruments().get(0).remembered());
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
    }

    @Test
    void searchesOnRequestThroughTheGate() {
        yahoo.searchResults = List.of(new PriceFetcher.Candidate("CSPX.L", "iShares Core S&P 500", "London", "ETF"));

        var found = service.searchSymbols(new SearchRequest("  CSPX "));

        assertEquals("CSPX", yahoo.lastQuery);
        assertEquals(1, found.size());
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        assertEquals("Wyszukiwanie symbolu: CSPX", gate.status().lastPurpose());
    }
}