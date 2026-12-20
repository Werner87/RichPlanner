package pl.richplanner.domain;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

/** Test helpers for comparing money without depending on BigDecimal scale. */
public final class TestMoney {

    private TestMoney() {}

    public static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }

    public static void assertMoney(String expected, BigDecimal actual) {
        assertTrue(
                new BigDecimal(expected).compareTo(actual) == 0,
                "expected " + expected + " but was " + actual);
    }

    public static void assertClose(double expected, BigDecimal actual, double tolerance) {
        double diff = Math.abs(expected - actual.doubleValue());
        assertTrue(diff <= tolerance, "expected " + expected + " +/- " + tolerance + " but was " + actual);
    }
}
