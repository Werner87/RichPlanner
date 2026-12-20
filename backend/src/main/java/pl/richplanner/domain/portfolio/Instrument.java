package pl.richplanner.domain.portfolio;

import java.math.BigDecimal;

/**
 * A tradable instrument. Reports give only ticker, name and category; everything else is optional
 * and maintained by the user, so it is null until filled in.
 *
 * @param isin       validated ISIN (see {@link Isin})
 * @param currency   quote currency as a 3-letter code; initially a guess from the ticker suffix
 * @param ter        total expense ratio as a fraction (0.0020 = 0.20%)
 * @param imagePath  file name of the picture inside the application's instrument-images folder
 */
public record Instrument(
        long id,
        String ticker,
        String name,
        String category,
        String isin,
        String currency,
        DistributionPolicy distributionPolicy,
        Replication replication,
        BigDecimal ter,
        String imagePath,
        String notes) {}
