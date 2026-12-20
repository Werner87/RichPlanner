package pl.richplanner.domain.portfolio;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Exchange rate with its provenance. {@code pair} is e.g. {@code USDPLN}; {@code source} is
 * REPORT (read from a report), IMPLIED (derived from a report valuation) or MANUAL (typed by the user).
 */
public record FxRate(String pair, LocalDate rateDate, BigDecimal rate, String source) {}
