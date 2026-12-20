package pl.richplanner.app;

import java.util.Map;
import java.util.Optional;
import pl.richplanner.domain.portfolio.AccountType;

/**
 * User choices for an import.
 *
 * <p>{@code accountType} and {@code accountName} apply only when the account does not exist yet.
 * {@code instrumentCurrencies} (ticker to currency code) sets the quote currency of instruments that are
 * new to the database; instruments already stored keep their currency, which is edited on the instrument card.
 * Cash and valuations are always in {@link #ACCOUNT_CURRENCY}, the currency XTB reports them in.
 */
public record ImportOptions(AccountType accountType, String accountName, Map<String, String> instrumentCurrencies) {

    public static final String ACCOUNT_CURRENCY = "PLN";

    public ImportOptions {
        instrumentCurrencies = Map.copyOf(instrumentCurrencies);
    }

    /** IKE reports create an IKE account; everything else a standard account. */
    public static ImportOptions defaultsFor(FilePreview preview) {
        boolean ike = "IKE".equalsIgnoreCase(preview.reportLabel());
        String number = preview.report().accountNumber();
        return new ImportOptions(
                ike ? AccountType.IKE : AccountType.STANDARD,
                ike ? "IKE" : "Konto XTB " + number,
                Map.of());
    }

    public Optional<String> currencyOverride(String ticker) {
        return Optional.ofNullable(instrumentCurrencies.get(ticker));
    }
}
