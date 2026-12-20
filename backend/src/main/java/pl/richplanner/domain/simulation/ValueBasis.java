package pl.richplanner.domain.simulation;

import java.math.BigDecimal;
import java.util.function.Function;

/** Which figure of a {@link MonthlyPoint} a goal or comparison refers to. */
public enum ValueBasis {
    NOMINAL(MonthlyPoint::nominalValue),
    REAL(MonthlyPoint::realValue),
    NET_NOMINAL(MonthlyPoint::netValue),
    NET_REAL(MonthlyPoint::netRealValue);

    private final Function<MonthlyPoint, BigDecimal> extractor;

    ValueBasis(Function<MonthlyPoint, BigDecimal> extractor) {
        this.extractor = extractor;
    }

    public BigDecimal valueOf(MonthlyPoint point) {
        return extractor.apply(point);
    }
}
