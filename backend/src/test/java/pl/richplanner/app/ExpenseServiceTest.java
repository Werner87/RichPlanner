package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.app.ExpenseService.ImportRequest;
import pl.richplanner.infra.db.Database;

class ExpenseServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-20T10:00:00Z"), ZoneOffset.UTC);
    private static final String SAMPLE = "Nazwa;Cena;Ilość;Razem\nMakaron;7,75;2;15,50\nMleko;3,49;1;3,49\n";

    @TempDir
    Path temp;

    private ExpenseService service;

    @BeforeEach
    void setUp() {
        service = new ExpenseService(Database.open(temp.resolve("t.db")), CLOCK);
    }

    private Path file(String name, String content) throws IOException {
        Path path = temp.resolve(name);
        Files.writeString(path, content);
        return path;
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void previewShowsTheItemsAndStoresNothing() throws IOException {
        ExpenseService.Preview preview = service.preview(file("a.csv", SAMPLE));

        assertEquals(2, preview.items().size());
        assertEquals(d("18.99"), preview.total());
        assertEquals("UTF-8", preview.encoding());
        assertTrue(preview.errors().isEmpty());
        assertNull(preview.duplicate());
        assertTrue(service.months().isEmpty());
    }

    @Test
    void previewSuggestsTheDayAndShopFromTheFileName() throws IOException {
        ExpenseService.Preview named = service.preview(file("paragon-carrefour-2026-10-16.csv", SAMPLE));
        assertEquals(java.time.LocalDate.of(2026, 10, 16), named.suggestedDate());
        assertEquals("Carrefour", named.suggestedStore());

        ExpenseService.Preview plain = service.preview(file("a.csv", SAMPLE));
        assertNull(plain.suggestedDate());
        assertNull(plain.suggestedStore());
        assertTrue(plain.errors().isEmpty());
    }

    @Test
    void importStoresThePurchaseAndItShowsUpInItsMonth() throws IOException {
        ExpenseService.Stored stored = service.importFile(
                file("a.csv", SAMPLE), new ImportRequest("2026-10-16", "Sklep testowy", "Jedzenie", false));

        assertEquals(2, stored.items());
        assertEquals(d("18.99"), stored.total());

        List<ExpenseService.PurchaseView> purchases = service.month("2026-10");
        assertEquals(1, purchases.size());
        ExpenseService.PurchaseView purchase = purchases.get(0);
        assertEquals("2026-10-16", purchase.purchasedOn());
        assertEquals("Sklep testowy", purchase.store());
        assertEquals(d("18.99"), purchase.total());
        assertEquals("Makaron", purchase.items().get(0).name());
        assertEquals("Jedzenie", purchase.items().get(0).category());
        assertEquals(d("7.75"), purchase.items().get(0).unitPrice());
        assertTrue(service.month("2026-09").isEmpty());
    }

    @Test
    void monthsAreSummedByCategoryNewestFirst() throws IOException {
        service.importFile(file("a.csv", SAMPLE), new ImportRequest("2026-10-16", null, "Jedzenie", false));
        service.importFile(file("b.csv", "Nazwa;Cena;Ilość;Razem\nPłyn;38,00;1;38,00\n"),
                new ImportRequest("2026-10-18", null, "Mieszkanie", false));
        service.importFile(file("c.csv", "Nazwa;Cena;Ilość;Razem\nBilet;4,00;2;8,00\n"),
                new ImportRequest("2026-09-30", null, "Transport", false));

        List<ExpenseService.MonthSummary> months = service.months();

        assertEquals(List.of("2026-10", "2026-09"), months.stream().map(ExpenseService.MonthSummary::month).toList());
        ExpenseService.MonthSummary october = months.get(0);
        assertEquals(d("56.99"), october.total());
        assertEquals(2, october.purchases());
        assertEquals(3, october.items());
        assertEquals("Mieszkanie", october.categories().get(0).name());
        assertEquals(d("38.00"), october.categories().get(0).total());
        assertEquals(d("18.99"), october.categories().get(1).total());
        assertEquals(d("8.00"), months.get(1).total());
    }

    @Test
    void theSameFileIsRefusedUnlessTheUserConfirms() throws IOException {
        Path path = file("a.csv", SAMPLE);
        service.importFile(path, new ImportRequest("2026-10-16", "Pierwszy", "Jedzenie", false));

        ExpenseService.Preview preview = service.preview(path);
        assertNotNull(preview.duplicate());
        assertEquals("2026-10-16", preview.duplicate().purchasedOn());

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> service.importFile(path, new ImportRequest("2026-10-17", "Drugi", "Jedzenie", false)));
        assertTrue(refused.getMessage().contains("2026-10-16"));
        assertEquals(1, service.month("2026-10").size());

        service.importFile(path, new ImportRequest("2026-10-17", "Drugi", "Jedzenie", true));
        assertEquals(2, service.month("2026-10").size());
    }

    @Test
    void aFileWithErrorsStoresNothing() throws IOException {
        Path path = file("a.csv", "Nazwa;Cena;Ilość;Razem\nDobry;1,00;1;1,00\nZły;abc;1;1,00\n");

        assertEquals(1, service.preview(path).errors().size());
        assertThrows(IllegalArgumentException.class,
                () -> service.importFile(path, new ImportRequest("2026-10-16", null, "Inne", false)));
        assertTrue(service.months().isEmpty());
    }

    @Test
    void readsFilesSavedInWindows1250() throws IOException {
        Path path = temp.resolve("excel.csv");
        Files.write(path, "Nazwa;Cena;Ilość;Razem\nŻółw czekoladowy;2,00;1;2,00\n".getBytes(Charset.forName("windows-1250")));

        ExpenseService.Preview preview = service.preview(path);

        assertEquals("Windows-1250", preview.encoding());
        assertEquals("Żółw czekoladowy", preview.items().get(0).name());
        assertTrue(preview.warnings().get(0).contains("Windows-1250"));
    }

    @Test
    void rejectsABadDateCategoryOrStore() throws IOException {
        Path path = file("a.csv", SAMPLE);

        assertThrows(IllegalArgumentException.class, () -> service.importFile(path, new ImportRequest("", null, "Jedzenie", false)));
        assertThrows(IllegalArgumentException.class, () -> service.importFile(path, new ImportRequest("16.10.2026", null, "Jedzenie", false)));
        assertThrows(IllegalArgumentException.class, () -> service.importFile(path, new ImportRequest("2027-05-01", null, "Jedzenie", false)));
        assertThrows(IllegalArgumentException.class, () -> service.importFile(path, new ImportRequest("1999-01-01", null, "Jedzenie", false)));
        assertThrows(IllegalArgumentException.class, () -> service.importFile(path, new ImportRequest("2026-10-16", null, "Wymyślona", false)));
        assertThrows(IllegalArgumentException.class,
                () -> service.importFile(path, new ImportRequest("2026-10-16", "x".repeat(61), "Jedzenie", false)));
        assertTrue(service.months().isEmpty());
    }

    @Test
    void anEmptyCategoryDefaultsToOther() throws IOException {
        service.importFile(file("a.csv", SAMPLE), new ImportRequest("2026-10-16", " ", "", false));

        ExpenseService.PurchaseView purchase = service.month("2026-10").get(0);
        assertEquals("Inne", purchase.items().get(0).category());
        assertNull(purchase.store());
    }

    @Test
    void deletingAPurchaseRemovesItsItems() throws IOException {
        long id = service.importFile(file("a.csv", SAMPLE), new ImportRequest("2026-10-16", null, "Jedzenie", false)).purchaseId();

        service.delete(id);

        assertTrue(service.month("2026-10").isEmpty());
        assertTrue(service.months().isEmpty());
        assertThrows(NoSuchElementException.class, () -> service.delete(id));
    }

    private void buy(String file, String day, String category, String total) throws IOException {
        service.importFile(file(file, "Nazwa;Cena;Ilość;Razem\nTowar "+ file +";"+ total +";1;"+ total +"\n"),
                new ImportRequest(day, null, category, false));
    }

    @Test
    void averageIsZeroWithoutPurchases() {
        ExpenseService.Average average = service.average(ExpenseService.Period.LAST_3);

        assertEquals(0, average.months());
        assertNull(average.from());
        assertEquals(0, average.monthlyTotal().signum());
        assertTrue(average.categories().isEmpty());
    }

    @Test
    void averageCountsMonthsWithoutPurchasesAsZero() throws IOException {
        // the clock is in October 2026: August and October have purchases, September has none
        buy("a.csv", "2026-08-10", "Jedzenie", "100,00");
        buy("b.csv", "2026-10-05", "Jedzenie", "200,00");
        buy("c.csv", "2026-10-06", "Transport", "100,00");

        ExpenseService.Average average = service.average(ExpenseService.Period.LAST_3);

        assertEquals(3, average.months());
        assertEquals("2026-08", average.from());
        assertEquals("2026-10", average.to());
        assertEquals(d("133.33"), average.monthlyTotal());
        assertEquals("Jedzenie", average.categories().get(0).name());
        assertEquals(d("100.00"), average.categories().get(0).total());
        assertEquals(d("33.33"), average.categories().get(1).total());
    }

    @Test
    void averageNeverReachesBackBeforeTheFirstPurchase() throws IOException {
        buy("a.csv", "2026-10-05", "Jedzenie", "300,00");

        for (ExpenseService.Period period : ExpenseService.Period.values()) {
            ExpenseService.Average average = service.average(period, 12);
            assertEquals(1, average.months(), period.name());
            assertEquals(d("300.00"), average.monthlyTotal(), period.name());
        }
    }

    @Test
    void averageWindowIsLimitedByThePeriodButAllReachesTheFirstPurchase() throws IOException {
        buy("a.csv", "2026-01-10", "Jedzenie", "120,00");
        buy("b.csv", "2026-10-10", "Jedzenie", "30,00");

        assertEquals(3, service.average(ExpenseService.Period.LAST_3).months());
        assertEquals(d("10.00"), service.average(ExpenseService.Period.LAST_3).monthlyTotal());
        assertEquals(10, service.average(ExpenseService.Period.ALL).months());
        assertEquals(d("15.00"), service.average(ExpenseService.Period.ALL).monthlyTotal());
        assertEquals(10, service.average(ExpenseService.Period.LAST_12).months());
    }

    @Test
    void averageTotalIsTheSumOfItsRoundedCategories() throws IOException {
        buy("a.csv", "2026-08-10", "Jedzenie", "10,00");
        buy("b.csv", "2026-09-10", "Transport", "10,00");
        buy("c.csv", "2026-10-10", "Zdrowie", "10,00");

        ExpenseService.Average average = service.average(ExpenseService.Period.LAST_3);

        // 3 x 3.33: the total is what the rounded category lines add up to, not the exact 10.00
        assertEquals(d("9.99"), average.monthlyTotal());
        java.math.BigDecimal parts = average.categories().stream().map(ExpenseService.CategoryTotal::total)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        assertEquals(0, average.monthlyTotal().compareTo(parts));
        assertThrows(IllegalArgumentException.class, () -> service.average(null));
    }

    @Test
    void averageCanCoverOnlyThisMonthOrTheLastTwoOrACustomNumberOfMonths() throws IOException {
        // the clock is in October 2026
        buy("a.csv", "2026-08-10", "Jedzenie", "90,00");
        buy("b.csv", "2026-09-10", "Jedzenie", "60,00");
        buy("c.csv", "2026-10-10", "Transport", "30,00");

        ExpenseService.Average thisMonth = service.average(ExpenseService.Period.THIS_MONTH);
        assertEquals(1, thisMonth.months());
        assertEquals("2026-10", thisMonth.from());
        assertEquals(d("30.00"), thisMonth.monthlyTotal());
        assertEquals("Transport", thisMonth.categories().get(0).name());

        ExpenseService.Average lastTwo = service.average(ExpenseService.Period.LAST_2);
        assertEquals(2, lastTwo.months());
        assertEquals("2026-09", lastTwo.from());
        assertEquals(d("45.00"), lastTwo.monthlyTotal());

        ExpenseService.Average custom = service.average(ExpenseService.Period.CUSTOM, 3);
        assertEquals(3, custom.months());
        assertEquals(d("60.00"), custom.monthlyTotal());
        assertEquals(1, service.average(ExpenseService.Period.CUSTOM, 1).months());
        // a window longer than the history is cut at the first purchase
        assertEquals(3, service.average(ExpenseService.Period.CUSTOM, 120).months());
    }

    @Test
    void thisMonthIsZeroWhenNothingWasBoughtThisMonth() throws IOException {
        buy("a.csv", "2026-08-10", "Jedzenie", "90,00");

        ExpenseService.Average average = service.average(ExpenseService.Period.THIS_MONTH);

        assertEquals(1, average.months());
        assertEquals(0, average.monthlyTotal().signum());
        assertTrue(average.categories().isEmpty());
    }

    @Test
    void aCustomPeriodNeedsASensibleNumberOfMonths() {
        for (Integer months : new Integer[] {null, 0, -1, ExpenseService.MAX_CUSTOM_MONTHS + 1}) {
            assertThrows(IllegalArgumentException.class, () -> service.average(ExpenseService.Period.CUSTOM, months));
        }
    }

    @Test
    void deletingAMonthRemovesOnlyThatMonth() throws IOException {
        buy("a.csv", "2026-10-05", "Jedzenie", "10,00");
        buy("b.csv", "2026-10-06", "Jedzenie", "20,00");
        buy("c.csv", "2026-09-30", "Jedzenie", "30,00");

        assertEquals(2, service.deleteMonth("2026-10"));

        assertTrue(service.month("2026-10").isEmpty());
        assertEquals(1, service.month("2026-09").size());
        assertThrows(NoSuchElementException.class, () -> service.deleteMonth("2026-10"));
        assertThrows(IllegalArgumentException.class, () -> service.deleteMonth("październik"));
        assertThrows(IllegalArgumentException.class, () -> service.deleteMonth(null));
    }

    @Test
    void rejectsAMonthItCannotRead() {
        assertThrows(IllegalArgumentException.class, () -> service.month("październik"));
        assertThrows(IllegalArgumentException.class, () -> service.month(null));
    }

    @Test
    void rejectsAFileThatIsTooLarge() throws IOException {
        Path big = temp.resolve("big.csv");
        Files.write(big, new byte[2 * 1024 * 1024 + 1]);

        assertThrows(IllegalArgumentException.class, () -> service.preview(big));
    }
}
