package pl.richplanner.domain.tax;

import java.math.BigDecimal;

/** Outcome of a withdrawal: what leaves the portfolio, the tax on it, and what the user keeps. */
public record WithdrawalResult(BigDecimal gross, BigDecimal tax, BigDecimal net) {}
