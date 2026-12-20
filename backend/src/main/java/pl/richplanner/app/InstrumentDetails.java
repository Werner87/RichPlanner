package pl.richplanner.app;

import java.math.BigDecimal;
import pl.richplanner.domain.portfolio.DistributionPolicy;
import pl.richplanner.domain.portfolio.Replication;

/**
 * User-edited fields of an instrument. Null or blank text clears a field.
 *
 * @param ter total expense ratio as a fraction (0.0020 = 0.20%), at most 0.10
 */
public record InstrumentDetails(
        String isin,
        String currency,
        DistributionPolicy distributionPolicy,
        Replication replication,
        BigDecimal ter,
        String notes) {}
