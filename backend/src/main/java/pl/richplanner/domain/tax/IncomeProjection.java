package pl.richplanner.domain.tax;

import java.math.BigDecimal;

/** Annual withdrawal and its monthly equivalent, before (gross) and after (net) tax. */
public record IncomeProjection(
        BigDecimal annualGross,
        BigDecimal annualTax,
        BigDecimal annualNet,
        BigDecimal monthlyGross,
        BigDecimal monthlyTax,
        BigDecimal monthlyNet) {}
