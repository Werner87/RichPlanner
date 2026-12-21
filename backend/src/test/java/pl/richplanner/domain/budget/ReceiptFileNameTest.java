package pl.richplanner.domain.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.budget.ReceiptFileName.Hints;

class ReceiptFileNameTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 20);

    private static Hints hints(String name) {
        return ReceiptFileName.from(name, TODAY);
    }

    @Test
    void readsAnIsoDateAndTheShopAroundIt() {
        Hints hints = hints("paragon-carrefour-2026-10-16.csv");

        assertEquals(LocalDate.of(2026, 10, 16), hints.date());
        assertEquals("Carrefour", hints.store());
    }

    @Test
    void readsDayFirstDatesWithDotsAndKeepsMixedCaseShopNames() {
        Hints hints = hints("Biedronka Jagiellonska 16.10.2026.csv");

        assertEquals(LocalDate.of(2026, 10, 16), hints.date());
        assertEquals("Biedronka Jagiellonska", hints.store());
    }

    @Test
    void readsCompactDatesInBothOrders() {
        assertEquals(LocalDate.of(2026, 10, 16), hints("lidl_20261016.csv").date());
        assertEquals(LocalDate.of(2026, 10, 16), hints("lidl_16102026.csv").date());
        assertEquals("Lidl", hints("lidl_16102026.csv").store());
    }

    @Test
    void readsTwoDigitYears() {
        assertEquals(LocalDate.of(2026, 10, 16), hints("zabka 16.10.26.csv").date());
    }

    @Test
    void capitalizesShopNamesWrittenInOneCase() {
        assertEquals("Mala Piekarnia", hints("mala_piekarnia_2026-10-01.csv").store());
        assertEquals("Auchan", hints("AUCHAN 2026-10-01.csv").store());
    }

    @Test
    void leavesTheShopEmptyWhenOnlyGenericWordsRemain() {
        Hints hints = hints("paragon 2026-10-16.csv");

        assertEquals(LocalDate.of(2026, 10, 16), hints.date());
        assertNull(hints.store());
    }

    @Test
    void findsOnlyTheShopWhenThereIsNoDate() {
        Hints hints = hints("Carrefour.csv");

        assertNull(hints.date());
        assertEquals("Carrefour", hints.store());
    }

    @Test
    void returnsNothingForNamesWithNoUsefulParts() {
        for (String name : new String[] {"export.csv", "paragon (3).csv", "12345.csv", "", "   "}) {
            Hints hints = hints(name);
            assertNull(hints.date(), name);
            assertNull(hints.store(), name);
        }
        assertNull(ReceiptFileName.from(null, TODAY).date());
    }

    @Test
    void ignoresDatesThatDoNotExistOrLieInTheFuture() {
        assertNull(hints("sklep 31.02.2026.csv").date());
        assertNull(hints("sklep 2031-01-01.csv").date());
        assertNull(hints("sklep 1999-01-01.csv").date());
        assertEquals("Sklep", hints("sklep 31.02.2026.csv").store());
    }

    @Test
    void takesALaterValidDateWhenAnEarlierNumberIsNotOne() {
        assertEquals(LocalDate.of(2026, 10, 16), hints("99-99-2026 sklep 2026-10-16.csv").date());
    }

    @Test
    void cutsAVeryLongShopNameToTheLimit() {
        assertEquals(60, hints("a".repeat(80) + ".csv").store().length());
    }
}