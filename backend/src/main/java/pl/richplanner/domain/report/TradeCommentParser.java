package pl.richplanner.domain.report;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses the trade comment of a purchase/sale operation. */
public final class TradeCommentParser {

    private static final String NUMBER = "(\\d+(?:\\.\\d+)?)";

    /** {@code (OPEN|CLOSE) (BUY|SELL) [ticker] volume[/totalVolume] @ price} */
    private static final Pattern PATTERN = Pattern.compile(
            "^(OPEN|CLOSE) (BUY|SELL)(?: (\\S+))? " + NUMBER + "(?:/" + NUMBER + ")? @ " + NUMBER + "$");

    private TradeCommentParser() {}

    public static Optional<TradeDetail> parse(String comment) {
        if (comment == null) {
            return Optional.empty();
        }
        Matcher matcher = PATTERN.matcher(comment.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String total = matcher.group(5);
        return Optional.of(new TradeDetail(
                matcher.group(1),
                matcher.group(2),
                matcher.group(3),
                new BigDecimal(matcher.group(4)),
                total == null ? null : new BigDecimal(total),
                new BigDecimal(matcher.group(6))));
    }
}
