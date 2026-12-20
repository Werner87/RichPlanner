package pl.richplanner.domain.report;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Maps the XTB "Type" of a cash operation to an {@link OperationKind}. Only types seen in verified
 * reports are listed; anything else is unknown and must block the import instead of being guessed.
 *
 * <p>"IKE deposit", "Transfer" and "Subaccount transfer" move money between the user's own accounts
 * and appear on both sides (negative in the source, positive in the target), so they are not capital.
 */
public final class OperationClassifier {

    private static final Map<String, OperationKind> BY_TYPE = Map.of(
            "deposit", OperationKind.EXTERNAL_DEPOSIT,
            "withdrawal", OperationKind.EXTERNAL_WITHDRAWAL,
            "ike deposit", OperationKind.INTERNAL_TRANSFER,
            "transfer", OperationKind.INTERNAL_TRANSFER,
            "subaccount transfer", OperationKind.INTERNAL_TRANSFER,
            "stock purchase", OperationKind.BUY,
            "stocks/etf sale", OperationKind.SELL,
            "free funds interest", OperationKind.INTEREST,
            "free funds interest tax", OperationKind.TAX);

    private OperationClassifier() {}

    public static Optional<OperationKind> classify(String xtbType) {
        return Optional.ofNullable(BY_TYPE.get(xtbType.strip().toLowerCase(Locale.ROOT)));
    }
}
