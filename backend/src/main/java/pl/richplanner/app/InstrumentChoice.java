package pl.richplanner.app;

/**
 * An instrument found in a report, with the quote currency an import would give it.
 *
 * @param existing the instrument is already stored, so its currency cannot be chosen at import
 *                 (it is edited on the instrument card)
 * @param guessed  the currency was inferred from the ticker suffix; when false and the instrument is new,
 *                 the suffix was not recognised and PLN is only a placeholder the user should fix
 */
public record InstrumentChoice(String ticker, String name, String currency, boolean existing, boolean guessed) {}
