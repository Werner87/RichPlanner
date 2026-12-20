package pl.richplanner.infra.xlsx;

import java.time.Instant;

/** Converts Excel serial dates (days since 1899-12-30) to instants. XTB reports are in UTC. */
final class ExcelDates {

    /** Serial number of 1970-01-01. */
    private static final double UNIX_EPOCH_SERIAL = 25569.0;

    private static final double SECONDS_PER_DAY = 86400.0;

    private ExcelDates() {}

    /** Result is rounded to the nearest second, which is the precision of the reports. */
    static Instant toInstant(double serial) {
        return Instant.ofEpochSecond(Math.round((serial - UNIX_EPOCH_SERIAL) * SECONDS_PER_DAY));
    }
}
