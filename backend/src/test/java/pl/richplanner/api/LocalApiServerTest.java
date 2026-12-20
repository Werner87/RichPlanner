package pl.richplanner.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.xlsx.ReportFixtures;

/** Exercises the real HTTP server on a loopback port with a temporary database. */
class LocalApiServerTest {

    private static final String TOKEN = "test-token";

    @TempDir
    Path dir;

    private LocalApiServer server;
    private HttpClient client;
    private String base;

    @BeforeEach
    void setUp() throws IOException {
        server = LocalApiServer.start(TOKEN, Database.open(dir.resolve("t.db")), dir);
        client = HttpClient.newHttpClient();
        base = "http://127.0.0.1:" + server.port();
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    private HttpResponse<byte[]> call(String method, String path, Object body, boolean withToken) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
        if (withToken) {
            builder.header(LocalApiServer.TOKEN_HEADER, TOKEN);
        }
        HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(Json.MAPPER.writeValueAsString(body));
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        return client.send(builder.method(method, publisher).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> call(String method, String path, Object body) throws Exception {
        return call(method, path, body, true);
    }

    private JsonNode json(HttpResponse<byte[]> response) throws IOException {
        return Json.MAPPER.readTree(response.body());
    }

    private Path report(String name, byte[] content) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, content);
        return file;
    }

    /** Previews and commits a main-account report; returns the commit response. */
    private HttpResponse<byte[]> importMainReport() throws Exception {
        Path file = report("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));
        JsonNode preview = json(call("POST", "/api/imports/preview", Map.of("path", file.toString()))).get(0);
        return call("POST", "/api/imports/commit", Map.of("previewId", preview.get("previewId").asText()));
    }

    @Test
    void requestsWithoutTheTokenAreRefusedButPreflightIsAnswered() throws Exception {
        assertEquals(401, call("GET", "/api/health", null, false).statusCode());
        assertEquals(401, call("GET", "/api/portfolio", null, false).statusCode());

        HttpResponse<byte[]> preflight = call("OPTIONS", "/api/portfolio", null, false);
        assertEquals(204, preflight.statusCode());
        assertTrue(preflight.headers().firstValue("Access-Control-Allow-Headers").orElse("")
                .contains(LocalApiServer.TOKEN_HEADER));
    }

    @Test
    void healthReportsTheSchemaVersion() throws Exception {
        JsonNode health = json(call("GET", "/api/health", null));

        assertEquals("ok", health.get("status").asText());
        assertEquals(4, health.get("schemaVersion").asInt());
    }

    @Test
    void unknownPathsAndMethodsAreRejected() throws Exception {
        assertEquals(404, call("GET", "/api/nothing", null).statusCode());
        assertEquals(405, call("DELETE", "/api/portfolio", null).statusCode());
        assertEquals(400, call("GET", "/api/instruments/abc/image", null).statusCode());
    }

    @Test
    void importedReportAppearsInThePortfolioWithMoneyAsExactStrings() throws Exception {
        assertEquals(0, json(call("GET", "/api/portfolio", null)).get("accounts").size());

        HttpResponse<byte[]> commit = importMainReport();
        assertEquals(200, commit.statusCode(), new String(commit.body()));
        assertEquals(8, json(commit).get("operationsAdded").asInt());

        JsonNode portfolio = json(call("GET", "/api/portfolio", null));
        assertEquals(1, portfolio.get("accounts").size());
        JsonNode totals = portfolio.get("totals");
        assertTrue(totals.get("netWorth").isTextual());
        assertEquals("1250.18", totals.get("netWorth").asText());
        assertEquals("ISAC.UK", portfolio.get("accounts").get(0).get("holdings").get(0).get("ticker").asText());
    }

    @Test
    void previewShowsWhatWouldHappenAndCommitConsumesIt() throws Exception {
        Path file = report("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));
        JsonNode preview = json(call("POST", "/api/imports/preview", Map.of("path", file.toString()))).get(0);

        assertTrue(preview.get("canImport").asBoolean());
        assertEquals(8, preview.get("newOperations").asInt());
        assertEquals("STANDARD", preview.get("accountType").asText());
        assertEquals(1, preview.get("instruments").size());
        assertEquals("ISAC.UK", preview.get("instruments").get(0).get("ticker").asText());
        assertEquals("USD", preview.get("instruments").get(0).get("currency").asText());
        assertEquals(0, json(call("GET", "/api/portfolio", null)).get("accounts").size());

        String id = preview.get("previewId").asText();
        assertEquals(200, call("POST", "/api/imports/commit", Map.of("previewId", id)).statusCode());
        assertEquals(404, call("POST", "/api/imports/commit", Map.of("previewId", id)).statusCode());
    }

    @Test
    void sameFileCannotBeImportedAgain() throws Exception {
        importMainReport();
        Path file = dir.resolve("PLN_10000001.xlsx");

        JsonNode preview = json(call("POST", "/api/imports/preview", Map.of("path", file.toString()))).get(0);

        assertTrue(preview.get("alreadyImported").asBoolean());
        assertFalse(preview.get("canImport").asBoolean());
        assertEquals(409, call("POST", "/api/imports/commit",
                Map.of("previewId", preview.get("previewId").asText())).statusCode());
        assertEquals(1, json(call("GET", "/api/imports", null)).size());
    }

    @Test
    void importOptionsAreValidated() throws Exception {
        Path file = report("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18));
        String id = json(call("POST", "/api/imports/preview", Map.of("path", file.toString()))).get(0)
                .get("previewId").asText();

        assertEquals(400, call("POST", "/api/imports/commit",
                Map.of("previewId", id, "instrumentCurrencies", Map.of("ISAC.UK", "DOLLAR"))).statusCode());
        assertEquals(400, call("POST", "/api/imports/commit",
                Map.of("previewId", id, "accountType", "WEIRD")).statusCode());
        assertEquals(200, call("POST", "/api/imports/commit",
                Map.of("previewId", id, "accountName", "Moje konto",
                        "instrumentCurrencies", Map.of("ISAC.UK", "eur"))).statusCode());
        assertEquals("Moje konto", json(call("GET", "/api/portfolio", null)).get("accounts").get(0).get("name").asText());
    }

    @Test
    void badInputGivesClearErrors() throws Exception {
        assertEquals(400, call("POST", "/api/imports/preview", Map.of("path", "")).statusCode());
        assertEquals(400, call("POST", "/api/imports/preview",
                Map.of("path", dir.resolve("missing.xlsx").toString())).statusCode());
        Path text = report("notes.txt", "x".getBytes());
        assertEquals(400, call("POST", "/api/imports/preview", Map.of("path", text.toString())).statusCode());
        assertEquals(400, call("POST", "/api/imports/commit", null).statusCode());
    }

    @Test
    void instrumentCardCanBeEditedWithValidation() throws Exception {
        importMainReport();
        JsonNode instruments = json(call("GET", "/api/instruments", null));
        long id = instruments.get(0).get("id").asLong();
        assertEquals("ISAC.UK", instruments.get(0).get("ticker").asText());

        HttpResponse<byte[]> bad = call("PUT", "/api/instruments/" + id, Map.of("isin", "IE00B6R52250"));
        assertEquals(400, bad.statusCode());
        assertNotNull(json(bad).get("error"));

        HttpResponse<byte[]> ok = call("PUT", "/api/instruments/" + id, Map.of(
                "isin", "ie00b6r52259", "currency", "usd", "distributionPolicy", "ACCUMULATING",
                "replication", "PHYSICAL", "ter", "0.0020"));
        assertEquals(200, ok.statusCode(), new String(ok.body()));
        JsonNode card = json(ok);
        assertEquals("IE00B6R52259", card.get("isin").asText());
        assertEquals("Irlandia", card.get("domicile").asText());
        assertEquals("ACCUMULATING", card.get("distributionPolicy").asText());
        assertEquals("0.0020", card.get("ter").asText());
    }

    @Test
    void instrumentPictureCanBeAttachedServedAndRemoved() throws Exception {
        importMainReport();
        long id = json(call("GET", "/api/instruments", null)).get(0).get("id").asLong();
        assertEquals(404, call("GET", "/api/instruments/" + id + "/image", null).statusCode());

        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        Path file = report("logo.png", png);
        assertEquals(200, call("PUT", "/api/instruments/" + id + "/image", Map.of("path", file.toString())).statusCode());

        HttpResponse<byte[]> served = call("GET", "/api/instruments/" + id + "/image", null);
        assertEquals(200, served.statusCode());
        assertEquals("image/png", served.headers().firstValue("Content-Type").orElse(""));
        assertArrayEquals(png, served.body());
        assertTrue(json(call("GET", "/api/instruments", null)).get(0).get("hasImage").asBoolean());

        assertEquals(204, call("DELETE", "/api/instruments/" + id + "/image", null).statusCode());
        assertEquals(404, call("GET", "/api/instruments/" + id + "/image", null).statusCode());
    }

    @Test
    void historyEndpointReturnsOnePointPerImport() throws Exception {
        importMainReport();

        JsonNode history = json(call("GET", "/api/portfolio/history", null));

        assertEquals(1, history.get("accounts").size());
        JsonNode points = history.get("accounts").get(0).get("points");
        assertEquals(1, points.size());
        assertEquals("1250.18", points.get(0).get("netWorth").asText());
    }

    @Test
    void settingsAreStoredAsValidatedJsonForKnownKeysOnly() throws Exception {
        assertTrue(json(call("GET", "/api/settings/dashboard.layout", null)).get("value").isNull());

        String layout = "{\"widgets\":[{\"id\":\"netWorth\",\"visible\":true}]}";
        assertEquals(200, call("PUT", "/api/settings/dashboard.layout", Map.of("value", layout)).statusCode());
        assertEquals(layout, json(call("GET", "/api/settings/dashboard.layout", null)).get("value").asText());

        assertEquals(400, call("PUT", "/api/settings/dashboard.layout", Map.of("value", "{not json")).statusCode());
        assertEquals(400, call("PUT", "/api/settings/dashboard.layout", Map.of("value", "x".repeat(20_001))).statusCode());
        assertEquals(404, call("GET", "/api/settings/secret", null).statusCode());
        assertEquals(404, call("PUT", "/api/settings/secret", Map.of("value", "1")).statusCode());
    }

    @Test
    void capitalHistoryEndpointReturnsCumulativeFlows() throws Exception {
        importMainReport();

        JsonNode points = json(call("GET", "/api/portfolio/capital-history", null))
                .get("accounts").get(0).get("points");

        assertEquals(5, points.size());
        JsonNode last = points.get(points.size() - 1);
        assertEquals(0, new java.math.BigDecimal("1450").compareTo(new java.math.BigDecimal(last.get("capital").asText())));
        assertEquals(0, new java.math.BigDecimal("400").compareTo(new java.math.BigDecimal(last.get("invested").asText())));
        assertTrue(last.get("date").asText().matches("\\d{4}-\\d{2}-\\d{2}"));
    }

    @Test
    void simulationEndpointRunsAForecastFromJson() throws Exception {
        String body = """
                {"startMode":"MANUAL","initialCapital":"1000.00","monthlyContribution":"100.00",
                 "annualReturn":"0.050000","annualInflation":"0.030000","horizonMonths":12,
                 "taxRate":"0.190000","goalAmount":"1500.00","goalBasis":"NET_NOMINAL"}
                """;

        var response = call("POST", "/api/simulations/run", new com.fasterxml.jackson.databind.ObjectMapper().readTree(body));

        assertEquals(200, response.statusCode());
        JsonNode scenario = json(response).get("scenarios").get(0);
        assertEquals("BASE", scenario.get("name").asText());
        assertEquals(13, scenario.get("points").size());
        assertTrue(scenario.get("goal").get("month").isInt());
    }

    @Test
    void simulationEndpointRejectsInvalidInputWithAReadableMessage() throws Exception {
        var bad = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"startMode\":\"MANUAL\",\"initialCapital\":\"-5\",\"annualReturn\":\"0.05\",\"annualInflation\":\"0\",\"horizonMonths\":12}");

        var response = call("POST", "/api/simulations/run", bad);

        assertEquals(400, response.statusCode());
        assertTrue(json(response).get("error").asText().contains("kapitał"));
    }
    @Test
    void scenariosCanBeSavedListedRunCopiedAndDeletedOverHttp() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var body = mapper.readTree("""
                {"name":"Plan","description":"","form":{"years":"1"},
                 "request":{"startMode":"MANUAL","initialCapital":"1000.00","monthlyContribution":"50.00",
                  "annualReturn":"0.050000","annualInflation":"0.030000","horizonMonths":12}}
                """);

        var created = call("POST", "/api/scenarios", body);
        assertEquals(201, created.statusCode());
        long id = json(created).get("id").asLong();

        assertEquals(1, json(call("GET", "/api/scenarios", null)).size());
        var run = call("POST", "/api/scenarios/" + id + "/run", null);
        assertEquals(200, run.statusCode());
        assertEquals(13, json(run).get("scenarios").get(0).get("points").size());

        var copy = call("POST", "/api/scenarios/" + id + "/copy", mapper.readTree("{\"name\":\"Plan 2\"}"));
        assertEquals(201, copy.statusCode());
        assertEquals(2, json(call("GET", "/api/scenarios", null)).size());

        assertEquals(204, call("DELETE", "/api/scenarios/" + id, null).statusCode());
        assertEquals(404, call("POST", "/api/scenarios/" + id + "/run", null).statusCode());
        assertEquals(400, call("POST", "/api/scenarios", mapper.readTree("{\"name\":\"\",\"request\":null}")).statusCode());
    }
    @Test
    void marketEndpointsListSeriesAndRejectBacktestsWithoutData() throws Exception {
        var overview = json(call("GET", "/api/market", null));
        assertEquals("CLOSED", overview.get("network").get("state").asText());
        assertEquals(0, overview.get("series").size());

        var noData = call("POST", "/api/market/backtest", java.util.Map.of("instrumentId", 1, "monthlyContribution", "100"));
        assertEquals(404, noData.statusCode());

        var badFile = call("POST", "/api/market/csv", java.util.Map.of("currency", "USD", "path", "C:\\nie-ma\\pliku.csv"));
        assertEquals(400, badFile.statusCode());
        assertEquals(400, call("POST", "/api/market/download", java.util.Map.of("instrumentId", 1, "source", "INNE", "symbol", "SPY")).statusCode());
        assertEquals(404, call("DELETE", "/api/market/series/99", null).statusCode());
    }}
