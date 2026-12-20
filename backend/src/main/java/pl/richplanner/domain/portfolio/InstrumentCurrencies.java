package pl.richplanner.domain.portfolio;

import java.util.Locale;
import java.util.Optional;

/**
 * Best-effort guess of an instrument's quote currency from its XTB ticker suffix. Reports do not
 * state the currency, so this is an assumption that the user can correct per instrument.
 *
 * <p>XTB's ".UK" ETFs are assumed to be quoted in USD (confirmed by the user for the instruments held).
 * A ".UK" stock is not guessed because UK shares are typically quoted in GBP.
 */
public final class InstrumentCurrencies {

    private InstrumentCurrencies() {}

    public static Optional<String> guess(String ticker, String category) {
        int dot = ticker.lastIndexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        return switch (ticker.substring(dot + 1).toUpperCase(Locale.ROOT)) {
            case "PL" -> Optional.of("PLN");
            case "US" -> Optional.of("USD");
            case "UK" -> "ETF".equalsIgnoreCase(category) ? Optional.of("USD") : Optional.empty();
            case "DE", "FR", "NL", "IT", "ES" -> Optional.of("EUR");
            default -> Optional.empty();
        };
    }
}
