package pl.richplanner.infra.market;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class MarketInfraTest {

    private static String sample() throws Exception {
        return Files.readString(Path.of(MarketInfraTest.class.getResource("/market/yahoo-sample-spy.json").toURI()));
    }

    @Test
    void readsAYahooChartResponseWithAdjustedPrices() throws Exception {
        var download = YahooClient.production().parse("SPY", sample());

        assertEquals("USD", download.currency());
        assertEquals(21, download.points().size());
        var first = download.points().get(0);
        assertTrue(first.adjClose().compareTo(first.close()) <= 0, "adjusted close is not above close");
        assertTrue(first.close().signum() > 0);
        for (int i = 1; i < download.points().size(); i++) {
            assertTrue(download.points().get(i).day().isAfter(download.points().get(i - 1).day()));
        }
    }

    @Test
    void convertsLondonPenceToPoundsAndSkipsEmptyDays() {
        String body = """
                {"chart":{"result":[{"meta":{"currency":"GBp","gmtoffset":0},
                 "timestamp":[1700000000,1700086400,1700172800],
                 "indicators":{"quote":[{"close":[1000.0,null,1100.0]}],"adjclose":[{"adjclose":[900.0,null,1000.0]}]}}],"error":null}}
                """;

        var download = YahooClient.production().parse("ISAC.L", body);

        assertEquals("GBP", download.currency());
        assertEquals(2, download.points().size());
        assertEquals(0, new java.math.BigDecimal("10").compareTo(download.points().get(0).close()));
        assertEquals(0, new java.math.BigDecimal("9").compareTo(download.points().get(0).adjClose()));
    }

    @Test
    void explainsYahooErrorsAndRejectsBadSymbols() {
        var client = YahooClient.production();

        var unknown = assertThrows(IllegalArgumentException.class, () -> client.parse("XYZ",
                "{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\",\"description\":\"No data found\"}}}"));
        assertTrue(unknown.getMessage().contains("No data found"));
        assertThrows(IllegalArgumentException.class, () -> client.parse("XYZ", "nie json"));
        assertThrows(IllegalArgumentException.class, () -> client.fetchDaily("spy; drop table"));
        assertThrows(IllegalArgumentException.class, () -> client.fetchDaily(""));
        assertThrows(IllegalArgumentException.class, () -> YahooClient.forLocalTest("https://example.com"));
    }

    @Test
    void downloadsFromALocalServerAndTranslatesFailures() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        String body = sample();
        server.createContext("/v8/finance/chart/SPY", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/v8/finance/chart/NOPE", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        try {
            var client = YahooClient.forLocalTest("http://127.0.0.1:" + server.getAddress().getPort());

            assertEquals(21, client.fetchDaily("SPY").points().size());
            var missing = assertThrows(IllegalArgumentException.class, () -> client.fetchDaily("NOPE"));
            assertTrue(missing.getMessage().contains("NOPE"));
        } finally {
            server.stop(0);
        }
        var offline = YahooClient.forLocalTest("http://127.0.0.1:" + server.getAddress().getPort());
        var failure = assertThrows(NetworkUnavailableException.class, () -> offline.fetchDaily("SPY"));
        assertTrue(failure.getMessage().contains("internet"));
    }

    @Test
    void theGateIsOpenOnlyWhileAnOperationRunsAndNeverTwiceAtOnce() {
        var gate = new NetworkGate(Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC));
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        assertNull(gate.status().lastUsedAt());

        String result = gate.use("test", () -> {
            assertEquals(NetworkGate.State.OPEN, gate.status().state());
            return "ok";
        });

        assertEquals("ok", result);
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        assertEquals("test", gate.status().lastPurpose());
        assertEquals(Instant.parse("2026-12-20T10:00:00Z"), gate.status().lastUsedAt());

        assertThrows(IllegalStateException.class, () -> gate.use("boom", () -> {
            throw new IllegalStateException("fail");
        }));
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
        // A second operation started from another thread while the first is running is refused.
        var refused = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        gate.use("outer", () -> {
            Thread other = new Thread(() -> {
                try {
                    gate.use("inner", () -> "x");
                } catch (RuntimeException e) {
                    refused.set(e);
                }
            });
            other.start();
            try {
                other.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
        assertTrue(refused.get() instanceof IllegalArgumentException);
        assertEquals(NetworkGate.State.CLOSED, gate.status().state());
    }
    @Test
    void readsCsvFilesFromStooqYahooAndPolishExports() {
        var stooq = CsvPriceParser.parse("Date,Open,High,Low,Close,Volume\n2024-01-02,1,2,0.5,10.5,100\n2024-01-03,1,2,0.5,11,100\n");
        assertEquals(2, stooq.points().size());
        assertEquals(1, stooq.notes().size(), "warns that no adjusted price is present");

        var yahoo = CsvPriceParser.parse("\uFEFFDate,Open,High,Low,Close,Adj Close,Volume\n2024-01-03,1,2,1,20,19,5\n2024-01-02,1,2,1,10,9.5,5\n");
        assertEquals(LocalDate.parse("2024-01-02"), yahoo.points().get(0).day());
        assertEquals(0, new java.math.BigDecimal("9.5").compareTo(yahoo.points().get(0).adjClose()));
        assertTrue(yahoo.notes().isEmpty());

        var polish = CsvPriceParser.parse("Data;Otwarcie;Zamknięcie\n02.01.2024;1;10,50\n03.01.2024;1;11,25\nbłędny;1;x\n");
        assertEquals(2, polish.points().size());
        assertEquals(0, new java.math.BigDecimal("10.50").compareTo(polish.points().get(0).close()));
        assertTrue(polish.notes().stream().anyMatch(n -> n.contains("Pominięto 1")));
    }

    @Test
    void refusesCsvFilesItCannotUnderstand() {
        assertThrows(IllegalArgumentException.class, () -> CsvPriceParser.parse("a,b\n1,2\n"));
        assertThrows(IllegalArgumentException.class, () -> CsvPriceParser.parse("Imie,Wiek\nAnia,3\nBartek,4\n"));
        assertThrows(IllegalArgumentException.class, () -> CsvPriceParser.parse("Date,Close\n2024-01-02,-5\n2024-01-03,abc\n"));
    }

    @Test
    void readsSearchResultsAndKeepsOnlyListingsOfTradableInstruments() {
        String body = """
                {"quotes":[
                 {"symbol":"CSPX.L","shortname":"ISHARES VII PLC","longname":"iShares Core S&P 500 UCITS ETF","exchDisp":"London","quoteType":"ETF"},
                 {"symbol":"CSPX.AS","shortname":"iShares Core S&P 500","exchDisp":"Amsterdam","quoteType":"ETF"},
                 {"symbol":"SPX-OPT","shortname":"an option","exchDisp":"X","quoteType":"OPTION"},
                 {"symbol":"bad symbol!","shortname":"x","exchDisp":"X","quoteType":"ETF"}],
                 "news":[]}
                """;

        var found = YahooClient.production().parseSearch(body);

        assertEquals(2, found.size());
        assertEquals("CSPX.L", found.get(0).symbol());
        assertEquals("iShares Core S&P 500 UCITS ETF", found.get(0).name());
        assertEquals("Amsterdam", found.get(1).exchange());
        assertThrows(IllegalArgumentException.class, () -> YahooClient.production().search("x"));
        assertThrows(IllegalArgumentException.class, () -> YahooClient.production().search("a;b<script>"));
        assertThrows(SymbolNotFoundException.class, () -> YahooClient.production().parse("X",
                "{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\",\"description\":\"No data found\"}}}"));
    }}
