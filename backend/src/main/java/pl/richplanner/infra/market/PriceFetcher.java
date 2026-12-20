package pl.richplanner.infra.market;

import java.util.List;

/** Something that can download daily prices for a symbol. The real one talks to the internet. */
public interface PriceFetcher {

    /** A listing found by a search: one line of one exchange. */
    record Candidate(String symbol, String name, String exchange, String type) {}

    YahooClient.Download fetchDaily(String symbol);

    /** Looks listings up by ISIN, ticker or name. Sources that cannot search return nothing. */
    default List<Candidate> search(String query) {
        return List.of();
    }
}