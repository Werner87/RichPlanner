package pl.richplanner.domain.portfolio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class IsinTest {

    @Test
    void acceptsWellKnownValidIsins() {
        assertEquals("US0378331005", Isin.parse("US0378331005").value());
        assertEquals("IE00B6R52259", Isin.parse("IE00B6R52259").value());
    }

    @Test
    void normalizesCaseAndSpaces() {
        assertEquals("IE00B6R52259", Isin.parse("  ie00b6r52259 ").value());
    }

    @Test
    void rejectsWrongCheckDigit() {
        assertThrows(IllegalArgumentException.class, () -> Isin.parse("US0378331006"));
    }

    @Test
    void rejectsWrongLengthAndCharacters() {
        assertThrows(IllegalArgumentException.class, () -> Isin.parse("US037833100"));
        assertThrows(IllegalArgumentException.class, () -> Isin.parse("1E00B6R52259"));
        assertThrows(IllegalArgumentException.class, () -> Isin.parse("IE00B6R5225X"));
    }

    @Test
    void namesDomicileFromCountryPrefix() {
        assertEquals("IE", Isin.parse("IE00B6R52259").countryCode());
        assertEquals(Optional.of("Irlandia"), Isin.parse("IE00B6R52259").domicile());
        assertTrue(Isin.parse("US0378331005").domicile().isPresent());
    }
}
