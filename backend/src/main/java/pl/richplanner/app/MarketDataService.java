package pl.richplanner.app;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.regex.Pattern;
import pl.richplanner.domain.market.Backtester;
import pl.richplanner.domain.market.HistoryStats;
import pl.richplanner.domain.market.PriceConversion;
import pl.richplanner.domain.market.PriceConversion.Quote;
import pl.richplanner.domain.market.PricePoint;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.market.CsvPriceParser;
import pl.richplanner.infra.market.NetworkGate;
import pl.richplanner.infra.market.PriceFetcher;
import pl.richplanner.infra.repo.InstrumentRepository;
import pl.richplanner.infra.repo.PriceRepository;
import pl.richplanner.infra.repo.PriceRepository.Series;
import pl.richplanner.infra.repo.SymbolRepository;
import pl.richplanner.infra.market.SymbolNotFoundException;
import pl.richplanner.infra.market.YahooClient;

/**
 * Historical prices and what can be learned from them. Prices come from a file the user picks or, on an
 * explicit request, from the internet through the {@link NetworkGate}. Everything is stored locally, so
 * a backtest never needs a connection. Nothing here touches real portfolio data.
 */
public final class MarketDataService {

    public static final String HOME_CURRENCY = "PLN";
    private static final long MAX_CSV_BYTES = 20L * 1024 * 1024;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final Pattern SYMBOL = Pattern.compile("[A-Za-z0-9.=^_\\-]{1,20}");

    /** What the screen needs: the connection state, the instruments with their symbols and all stored series. */
    public record Overview(NetworkGate.Status network, List<InstrumentRow> instruments, List<Series> series) {}

    public record InstrumentRow(long id, String ticker, String name, String currency, String suggestedSymbol, boolean remembered) {}

    public record DownloadRequest(long instrumentId, String source, String symbol) {}

    public record SearchRequest(String query) {}

    public record FxRequest(String currency) {}

    public record CsvRequest(Long instrumentId, String currency, Path file) {}

    public record BacktestRequest(
            long instrumentId,
            LocalDate from,
            LocalDate to,
            BigDecimal initialAmount,
            BigDecimal monthlyContribution,
            BigDecimal taxRate,
            BigDecimal annualInflation) {}

    public record SeriesInfo(String symbol, String source, String currency, LocalDate from, LocalDate to, int count) {}

    /** {@code fx} is null when the instrument is already quoted in zloty. */
    public record BacktestResponse(
            String instrument,
            SeriesInfo price,
            SeriesInfo fx,
            Backtester.Result result,
            List<String> notes) {}

    public record StatsResponse(
            String instrument,
            SeriesInfo price,
            SeriesInfo fx,
            HistoryStats.Stats inZloty,
            HistoryStats.Stats inOwnCurrency,
            List<String> notes) {}

    private final Database database;
    private final NetworkGate gate;
    private final PriceFetcher yahoo;
    private final Clock clock;
    private final InstrumentRepository instruments = new InstrumentRepository();
    private final PriceRepository prices = new PriceRepository();
    private final SymbolRepository symbols = new SymbolRepository();

    public MarketDataService(Database database, NetworkGate gate, PriceFetcher yahoo, Clock clock) {
        this.database = database;
        this.gate = gate;
        this.yahoo = yahoo;
        this.clock = clock;
    }

    public Overview overview() {
        return database.withConnection(connection -> {
            Map<Long, String> remembered = symbols.remembered(connection, "YAHOO");
            return new Overview(
                    gate.status(),
                    instruments.findAll(connection).stream()
                            .map(i -> new InstrumentRow(i.id(), i.ticker(), i.name(), i.currency(),
                                    remembered.getOrDefault(i.id(), suggestSymbol(i.ticker())), remembered.containsKey(i.id())))
                            .toList(),
                    prices.findAll(connection));
        });
    }
    /** XTB writes the exchange as a suffix (ISAC.UK); Yahoo uses its own (ISAC.L). A starting point, editable by the user. */
    public static String suggestSymbol(String ticker) {
        int dot = ticker.lastIndexOf('.');
        if (dot < 0) {
            return ticker;
        }
        String base = ticker.substring(0, dot);
        return switch (ticker.substring(dot + 1).toUpperCase(Locale.ROOT)) {
            case "UK" -> base + ".L";
            case "US" -> base;
            case "PL" -> base + ".WA";
            case "DE" -> base + ".DE";
            case "FR" -> base + ".PA";
            case "NL" -> base + ".AS";
            case "CH" -> base + ".SW";
            case "IT" -> base + ".MI";
            case "ES" -> base + ".MC";
            default -> ticker;
        };
    }

    /** Other spellings worth trying when the first symbol is not found, best guess first. */
    static List<String> alternativeSymbols(String ticker) {
        int dot = ticker.lastIndexOf('.');
        if (dot < 0) {
            return List.of();
        }
        String base = ticker.substring(0, dot);
        List<String> options = switch (ticker.substring(dot + 1).toUpperCase(Locale.ROOT)) {
            case "UK" -> List.of(base + ".L");
            case "US" -> List.of(base, base + ".US");
            case "PL" -> List.of(base + ".WA");
            case "DE" -> List.of(base + ".DE", base + ".F");
            case "FR" -> List.of(base + ".PA");
            case "NL" -> List.of(base + ".AS");
            case "CH" -> List.of(base + ".SW");
            case "IT" -> List.of(base + ".MI");
            case "ES" -> List.of(base + ".MC");
            default -> List.of();
        };
        return options;
    }

    /** Looks listings up in Yahoo Finance by ISIN, ticker or name, on the user's request. */
    public List<PriceFetcher.Candidate> searchSymbols(SearchRequest request) {
        String query = request.query() == null ? "" : request.query().trim();
        return gate.use("Wyszukiwanie symbolu: " + query, () -> yahoo.search(query));
    }
    /**
     * Downloads the instrument's prices and, when they are not in zloty, the exchange rate to zloty, in one
     * go. The connection is open only while downloading; the result is saved afterwards.
     */
    public Series downloadPrices(DownloadRequest request) {
        if (!"YAHOO".equals(request.source())) {
            throw new IllegalArgumentException("Nieznane źródło danych. Obsługiwane: Yahoo Finance (pobieranie) lub plik CSV.");
        }
        String symbol = request.symbol() == null ? "" : request.symbol().trim();
        if (!SYMBOL.matcher(symbol).matches()) {
            throw new IllegalArgumentException("Nieprawidłowy symbol. Użyj liter, cyfr i znaków . = ^ _ - (np. ISAC.L).");
        }
        Instrument instrument = database.withConnection(c -> instruments.findById(c, request.instrumentId()))
                .orElseThrow(() -> new NoSuchElementException("Nie ma takiego instrumentu."));

        record Fetched(YahooClient.Download price, YahooClient.Download fx) {}
        Fetched fetched = gate.use("Pobieranie notowań " + symbol, () -> {
            YahooClient.Download price = fetchWithFallback(instrument, symbol);
            var fx = needsFx(price.currency()) ? yahoo.fetchDaily(fxSymbol(price.currency())) : null;
            return new Fetched(price, fx);
        });

        var now = clock.instant();
        return database.inTransaction(connection -> {
            if (fetched.fx() != null) {
                prices.replaceFx(connection, fetched.price().currency(), HOME_CURRENCY, "YAHOO",
                        fetched.fx().symbol(), now, fetched.fx().points());
            }
            String used = fetched.price().symbol();
            long id = prices.replacePrice(connection, instrument.id(), fetched.price().currency(), "YAHOO", used, now,
                    fetched.price().points());
            // The symbol that worked is remembered, so the next download starts with it.
            symbols.remember(connection, instrument.id(), "YAHOO", used, now);
            return prices.findById(connection, id).orElseThrow();
        });
    }

    /**
     * Tries the symbol the user gave; if Yahoo does not know it, the usual spellings of the XTB ticker, and
     * finally a search by ISIN (or the ticker without its exchange suffix), accepting a listing only when it
     * is quoted in the instrument's own currency. Runs inside one open connection.
     */
    private YahooClient.Download fetchWithFallback(Instrument instrument, String symbol) {
        List<String> tried = new ArrayList<>();
        List<String> order = new ArrayList<>(List.of(symbol));
        alternativeSymbols(instrument.ticker()).stream().filter(s -> !order.contains(s)).forEach(order::add);
        for (String candidate : order) {
            try {
                return yahoo.fetchDaily(candidate);
            } catch (SymbolNotFoundException e) {
                tried.add(candidate);
            }
        }
        String query = instrument.isin() != null && !instrument.isin().isBlank()
                ? instrument.isin()
                : instrument.ticker().contains(".") ? instrument.ticker().substring(0, instrument.ticker().lastIndexOf('.')) : instrument.ticker();
        int attempts = 0;
        for (PriceFetcher.Candidate candidate : yahoo.search(query)) {
            if (tried.contains(candidate.symbol()) || attempts >= 5) {
                continue;
            }
            attempts++;
            try {
                YahooClient.Download download = yahoo.fetchDaily(candidate.symbol());
                if (instrument.currency() == null || instrument.currency().equals(download.currency())) {
                    return download;
                }
                tried.add(candidate.symbol() + " (" + download.currency() + ")");
            } catch (SymbolNotFoundException e) {
                tried.add(candidate.symbol());
            }
        }
        throw new SymbolNotFoundException("Nie udało się znaleźć notowań dla " + instrument.ticker() + " w Yahoo Finance. Sprawdzone symbole: "
                + String.join(", ", tried) + ". Użyj „Znajdź symbol”, żeby wybrać właściwy ręcznie.");
    }
    /** Downloads only an exchange rate to zloty (e.g. USD), for a price series that came from a file. */
    public Series downloadFx(FxRequest request) {
        String currency = normalizeCurrency(request.currency());
        if (!needsFx(currency)) {
            throw new IllegalArgumentException("Waluta " + currency + " nie wymaga kursu, bo to waluta domowa.");
        }
        String symbol = fxSymbol(currency);
        var fx = gate.use("Pobieranie kursu " + currency + "/" + HOME_CURRENCY, () -> yahoo.fetchDaily(symbol));
        var now = clock.instant();
        return database.inTransaction(connection -> {
            long id = prices.replaceFx(connection, currency, HOME_CURRENCY, "YAHOO", symbol, now, fx.points());
            return prices.findById(connection, id).orElseThrow();
        });
    }

    /** Loads prices from a CSV file: with an instrument id its price series, without it an exchange rate to zloty. */
    public Series importCsv(CsvRequest request) {
        String currency = normalizeCurrency(request.currency());
        String text = readCsv(request.file());
        CsvPriceParser.Parsed parsed = CsvPriceParser.parse(text);
        String name = request.file().getFileName().toString();
        var now = clock.instant();
        return database.inTransaction(connection -> {
            long id;
            if (request.instrumentId() != null) {
                instruments.findById(connection, request.instrumentId())
                        .orElseThrow(() -> new NoSuchElementException("Nie ma takiego instrumentu."));
                id = prices.replacePrice(connection, request.instrumentId(), currency, "CSV", name, now, parsed.points());
            } else {
                if (!needsFx(currency)) {
                    throw new IllegalArgumentException("Kurs walutowy ma sens tylko dla waluty innej niż " + HOME_CURRENCY + ".");
                }
                id = prices.replaceFx(connection, currency, HOME_CURRENCY, "CSV", name, now, parsed.points());
            }
            return prices.findById(connection, id).orElseThrow();
        });
    }

    public void deleteSeries(long seriesId) {
        database.runInTransaction(connection -> {
            prices.findById(connection, seriesId).orElseThrow(() -> new NoSuchElementException("Nie ma takich danych."));
            prices.delete(connection, seriesId);
        });
    }

    public BacktestResponse backtest(BacktestRequest request) {
        Loaded loaded = load(request.instrumentId());
        Backtester.Params params = new Backtester.Params(request.from(), request.to(),
                orZero(request.initialAmount()), orZero(request.monthlyContribution()),
                orZero(request.taxRate()), orZero(request.annualInflation()));
        Backtester.Result result = Backtester.run(loaded.quotes(), params);
        List<String> notes = new ArrayList<>(loaded.notes());
        notes.addAll(result.notes());
        return new BacktestResponse(loaded.instrument().ticker(), info(loaded.price(), loaded.pricePoints()),
                loaded.fx() == null ? null : info(loaded.fx(), loaded.fxPoints()), result, notes);
    }

    public StatsResponse stats(long instrumentId) {
        Loaded loaded = load(instrumentId);
        HistoryStats.Stats own = HistoryStats.compute(PriceConversion.toQuotes(loaded.pricePoints(), null));
        return new StatsResponse(loaded.instrument().ticker(), info(loaded.price(), loaded.pricePoints()),
                loaded.fx() == null ? null : info(loaded.fx(), loaded.fxPoints()),
                HistoryStats.compute(loaded.quotes()), own, loaded.notes());
    }

    // ---- helpers ----

    private record Loaded(
            Instrument instrument, Series price, List<PricePoint> pricePoints, Series fx, List<PricePoint> fxPoints,
            List<Quote> quotes, List<String> notes) {}

    private Loaded load(long instrumentId) {
        return database.withConnection(connection -> {
            Instrument instrument = instruments.findById(connection, instrumentId)
                    .orElseThrow(() -> new NoSuchElementException("Nie ma takiego instrumentu."));
            Series price = prices.findPrice(connection, instrumentId).orElseThrow(() -> new IllegalArgumentException(
                    "Brak danych historycznych dla " + instrument.ticker() + ". Pobierz je albo wczytaj plik CSV."));
            List<PricePoint> pricePoints = prices.points(connection, price.id());
            Series fx = null;
            List<PricePoint> fxPoints = null;
            if (needsFx(price.currency())) {
                fx = prices.findFx(connection, price.currency(), HOME_CURRENCY).orElseThrow(() -> new IllegalArgumentException(
                        "Notowania są w " + price.currency() + ", a brakuje kursu " + price.currency() + "/" + HOME_CURRENCY
                                + ". Pobierz kurs albo wczytaj plik z kursem."));
                fxPoints = prices.points(connection, fx.id());
            }
            List<Quote> quotes = PriceConversion.toQuotes(pricePoints, fxPoints);
            if (quotes.size() < 2) {
                throw new IllegalArgumentException("Po przeliczeniu na " + HOME_CURRENCY
                        + " nie zostało dość notowań. Sprawdź, czy kurs walutowy obejmuje ten sam okres co ceny.");
            }
            List<String> notes = new ArrayList<>();
            if (instrument.currency() != null && !instrument.currency().equals(price.currency())) {
                notes.add("Waluta notowań w pobranych danych (" + price.currency() + ") różni się od waluty instrumentu na jego karcie ("
                        + instrument.currency() + "). Test używa waluty z danych.");
            }
            if (fxPoints != null && quotes.size() < pricePoints.size()) {
                notes.add("Pominięto " + (pricePoints.size() - quotes.size()) + " pierwszych notowań, bo kurs walutowy zaczyna się później.");
            }
            if ("YAHOO".equals(price.source())) {
                notes.add("Dane z Yahoo Finance (nieoficjalne źródło), ceny skorygowane o dywidendy i splity.");
            }
            return new Loaded(instrument, price, pricePoints, fx, fxPoints, quotes, notes);
        });
    }

    private static SeriesInfo info(Series series, List<PricePoint> points) {
        return new SeriesInfo(series.symbol(), series.source(), series.currency(),
                points.get(0).day(), points.get(points.size() - 1).day(), points.size());
    }

    private static boolean needsFx(String currency) {
        return !HOME_CURRENCY.equals(currency);
    }

    private static String fxSymbol(String currency) {
        return currency + HOME_CURRENCY + "=X";
    }

    private static String normalizeCurrency(String currency) {
        String normalized = currency == null ? "" : currency.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Podaj walutę jako trzyliterowy kod, np. USD, EUR albo PLN.");
        }
        return normalized;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String readCsv(Path file) {
        try {
            if (Files.size(file) > MAX_CSV_BYTES) {
                throw new IllegalArgumentException("Plik jest zbyt duży (limit 20 MB).");
            }
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new IllegalArgumentException("Nie udało się odczytać pliku.");
        }
    }
}