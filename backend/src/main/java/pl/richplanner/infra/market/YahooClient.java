package pl.richplanner.infra.market;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import pl.richplanner.domain.market.PricePoint;

/**
 * Downloads daily prices from Yahoo Finance's public endpoints, which need no account or key. They are
 * unofficial and may change or stop working. Each call sends one request containing only a symbol or a
 * search phrase; no personal data, no cookies. A new connection is opened for the call and closed when it ends.
 */
public final class YahooClient implements PriceFetcher {

    public static final String PRODUCTION_URL = "https://query1.finance.yahoo.com";

    private static final Set<String> ALLOWED_HOSTS = Set.of("query1.finance.yahoo.com", "query2.finance.yahoo.com");
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z0-9.=^_\\-]{1,20}");
    private static final Pattern QUERY = Pattern.compile("[\\p{L}\\p{N} .&'()\\-]{2,60}");
    private static final Set<String> SEARCHABLE_TYPES = Set.of("ETF", "EQUITY", "MUTUALFUND", "INDEX", "CURRENCY");

    /** Prices of one symbol, in {@code currency} (pence are converted to pounds). */
    public record Download(String symbol, String currency, List<PricePoint> points) {}

    private final String baseUrl;
    private final ObjectMapper mapper = new ObjectMapper();

    private YahooClient(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public static YahooClient production() {
        return new YahooClient(PRODUCTION_URL);
    }

    /** For tests only: a local server standing in for Yahoo. Anything but a loopback address is refused. */
    static YahooClient forLocalTest(String baseUrl) {
        URI uri = URI.create(baseUrl);
        if (!"127.0.0.1".equals(uri.getHost()) && !"localhost".equals(uri.getHost())) {
            throw new IllegalArgumentException("only loopback addresses are allowed in tests");
        }
        return new YahooClient(baseUrl);
    }

    @Override
    public Download fetchDaily(String symbol) {
        if (symbol == null || !SYMBOL.matcher(symbol).matches()) {
            throw new IllegalArgumentException("Nieprawidłowy symbol. Użyj liter, cyfr i znaków . = ^ _ - (np. ISAC.L).");
        }
        HttpResponse<String> response = get(baseUrl + "/v8/finance/chart/" + URLEncoder.encode(symbol, StandardCharsets.UTF_8)
                + "?range=max&interval=1d&events=div%2Csplits&includeAdjustedClose=true");
        return switch (response.statusCode()) {
            case 200 -> parse(symbol, response.body());
            case 404 -> throw new SymbolNotFoundException(
                    "Nie znaleziono symbolu " + symbol + " w Yahoo Finance. Sprawdź zapis symbolu (np. ISAC.L zamiast ISAC.UK).");
            case 429 -> throw new IllegalArgumentException("Yahoo Finance odmówiło z powodu zbyt wielu zapytań. Spróbuj za kilka minut.");
            default -> throw new IllegalArgumentException("Yahoo Finance odpowiedziało błędem (HTTP " + response.statusCode() + ").");
        };
    }

    @Override
    public List<Candidate> search(String query) {
        if (query == null || !QUERY.matcher(query.trim()).matches()) {
            throw new IllegalArgumentException("Podaj do wyszukania ISIN, ticker albo nazwę (2–60 znaków, bez znaków specjalnych).");
        }
        HttpResponse<String> response = get(baseUrl + "/v1/finance/search?newsCount=0&quotesCount=10&q="
                + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8));
        if (response.statusCode() == 429) {
            throw new IllegalArgumentException("Yahoo Finance odmówiło z powodu zbyt wielu zapytań. Spróbuj za kilka minut.");
        }
        if (response.statusCode() != 200) {
            throw new IllegalArgumentException("Wyszukiwanie w Yahoo Finance zwróciło błąd (HTTP " + response.statusCode() + ").");
        }
        return parseSearch(response.body());
    }

    /** Reads a search response. Public so it can be tested against saved samples without a connection. */
    public List<Candidate> parseSearch(String body) {
        JsonNode quotes;
        try {
            quotes = mapper.readTree(body).path("quotes");
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Odpowiedź Yahoo Finance ma nieoczekiwany format.");
        }
        List<Candidate> found = new ArrayList<>();
        for (JsonNode quote : quotes) {
            String symbol = quote.path("symbol").asText("");
            String type = quote.path("quoteType").asText("");
            if (!SYMBOL.matcher(symbol).matches() || !SEARCHABLE_TYPES.contains(type)) {
                continue;
            }
            String name = quote.path("longname").asText(quote.path("shortname").asText(""));
            found.add(new Candidate(symbol, name, quote.path("exchDisp").asText(quote.path("exchange").asText("")), type));
        }
        return List.copyOf(found);
    }

    private HttpResponse<String> get(String url) {
        URI uri = URI.create(url);
        if (baseUrl.equals(PRODUCTION_URL) && !ALLOWED_HOSTS.contains(uri.getHost())) {
            throw new IllegalStateException("host not allowed");
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "Mozilla/5.0 (compatible; RichPlanner/0.1)")
                .header("Accept", "application/json")
                .GET()
                .build();
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NetworkUnavailableException("Pobieranie zostało przerwane.", e);
        } catch (IOException e) {
            throw new NetworkUnavailableException(
                    "Brak połączenia z internetem albo serwer nie odpowiada. Włącz sieć i spróbuj ponownie.", e);
        }
    }

    /** Reads a chart response. Public so it can be tested against saved samples without a connection. */
    public Download parse(String symbol, String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Odpowiedź Yahoo Finance ma nieoczekiwany format.");
        }
        JsonNode error = root.path("chart").path("error");
        if (!error.isMissingNode() && !error.isNull()) {
            String message = "Yahoo Finance: " + error.path("description").asText("błąd bez opisu") + ".";
            if ("Not Found".equals(error.path("code").asText())) {
                throw new SymbolNotFoundException(message);
            }
            throw new IllegalArgumentException(message);
        }
        JsonNode result = root.path("chart").path("result").path(0);
        JsonNode timestamps = result.path("timestamp");
        JsonNode closes = result.path("indicators").path("quote").path(0).path("close");
        JsonNode adjusted = result.path("indicators").path("adjclose").path(0).path("adjclose");
        if (!timestamps.isArray() || !closes.isArray() || timestamps.size() != closes.size()) {
            throw new IllegalArgumentException("Yahoo Finance nie zwróciło notowań dla symbolu " + symbol + ".");
        }

        String currency = result.path("meta").path("currency").asText("");
        long offset = result.path("meta").path("gmtoffset").asLong(0);
        // London lists some lines in pence: 100 GBp is 1 GBP.
        boolean pence = currency.equals("GBp") || currency.equals("GBX");
        BigDecimal factor = pence ? new BigDecimal("0.01") : BigDecimal.ONE;
        if (pence) {
            currency = "GBP";
        }

        TreeMap<LocalDate, PricePoint> byDay = new TreeMap<>();
        for (int i = 0; i < timestamps.size(); i++) {
            if (closes.get(i).isNull() || closes.get(i).asDouble() <= 0) {
                continue;
            }
            LocalDate day = Instant.ofEpochSecond(timestamps.get(i).asLong() + offset).atZone(ZoneOffset.UTC).toLocalDate();
            BigDecimal close = scaled(closes.get(i).asDouble(), factor);
            JsonNode adj = adjusted.isArray() && adjusted.size() > i ? adjusted.get(i) : null;
            BigDecimal adjClose = adj == null || adj.isNull() || adj.asDouble() <= 0 ? close : scaled(adj.asDouble(), factor);
            byDay.put(day, new PricePoint(day, close, adjClose));
        }
        if (byDay.size() < 2) {
            throw new IllegalArgumentException("Yahoo Finance zwróciło za mało notowań dla symbolu " + symbol + ".");
        }
        if (currency.isBlank()) {
            throw new IllegalArgumentException("Yahoo Finance nie podało waluty notowań dla symbolu " + symbol + ".");
        }
        return new Download(symbol, currency, List.copyOf(byDay.values()));
    }

    private static BigDecimal scaled(double value, BigDecimal factor) {
        return BigDecimal.valueOf(value).multiply(factor).setScale(6, java.math.RoundingMode.HALF_EVEN);
    }
}