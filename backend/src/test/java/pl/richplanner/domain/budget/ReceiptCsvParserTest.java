package pl.richplanner.domain.budget;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import pl.richplanner.domain.budget.ReceiptCsvParser.Parsed;

class ReceiptCsvParserTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void readsPolishSpreadsheetExportWithHeaderSemicolonsAndDecimalCommas() {
        Parsed parsed = ReceiptCsvParser.parse(
                "Nazwa produktu;Cena za sztukę;Ilość;Cena razem\n"
                        + "Makaron testowy 250 g;7,75;2;15,50\n"
                        + "Mleko 1 l;3,49;1;3,49\n");

        assertTrue(parsed.errors().isEmpty());
        assertTrue(parsed.warnings().isEmpty());
        assertTrue(parsed.header());
        assertEquals(';', parsed.delimiter());
        assertEquals(2, parsed.items().size());
        ReceiptCsvParser.Item first = parsed.items().get(0);
        assertEquals("Makaron testowy 250 g", first.name());
        assertEquals(d("7.75"), first.unitPrice());
        assertEquals(d("2"), first.quantity());
        assertEquals(d("15.50"), first.total());
        assertEquals(2, first.line());
        assertEquals(d("18.99"), parsed.total());
    }

    @Test
    void readsFilesWithoutHeaderInTheOrderNamePriceQuantityTotal() {
        Parsed parsed = ReceiptCsvParser.parse("Chleb;4,20;1;4,20\nJogurt;2,50;3;7,50");

        assertFalse(parsed.header());
        assertEquals(2, parsed.items().size());
        assertEquals(d("11.70"), parsed.total());
    }

    @Test
    void readsCommaSeparatedFilesWithDotDecimals() {
        Parsed parsed = ReceiptCsvParser.parse("name,unit price,qty,total\nApple,1.20,5,6.00\n");

        assertEquals(',', parsed.delimiter());
        assertEquals(1, parsed.items().size());
        assertEquals(d("6.00"), parsed.items().get(0).total());
    }

    @Test
    void findsColumnsByTheirNamesInAnyOrder() {
        Parsed parsed = ReceiptCsvParser.parse("Razem;Ilość;Nazwa;Cena\n15,50;2;Makaron;7,75\n");

        ReceiptCsvParser.Item item = parsed.items().get(0);
        assertEquals("Makaron", item.name());
        assertEquals(d("7.75"), item.unitPrice());
        assertEquals(d("2"), item.quantity());
        assertEquals(d("15.50"), item.total());
    }

    @Test
    void acceptsQuantityMarksCurrencySuffixesAndThousandsSeparators() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nPralka;1 299,00 zł;×2;2 598,00 zł\nSól;1,5;x3;4,50\n");

        assertTrue(parsed.errors().isEmpty(), parsed.errors().toString());
        assertEquals(d("1299.00"), parsed.items().get(0).unitPrice());
        assertEquals(d("2"), parsed.items().get(0).quantity());
        assertEquals(d("2598.00"), parsed.items().get(0).total());
        assertEquals(d("3"), parsed.items().get(1).quantity());
    }

    @Test
    void acceptsFractionalQuantitiesForGoodsSoldByWeight() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nSer;42,90;0,345;14,80\n");

        assertTrue(parsed.errors().isEmpty());
        assertTrue(parsed.warnings().isEmpty(), parsed.warnings().toString());
        assertEquals(d("0.345"), parsed.items().get(0).quantity());
        assertEquals(d("14.80"), parsed.items().get(0).total());
    }

    @Test
    void warnsWhenTheTotalDiffersFromPriceTimesQuantityAndKeepsTheTotal() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nKawa;10,00;2;19,00\n");

        assertTrue(parsed.errors().isEmpty());
        assertEquals(1, parsed.warnings().size());
        assertTrue(parsed.warnings().get(0).contains("różni się"));
        assertEquals(d("19.00"), parsed.items().get(0).total());
    }

    @Test
    void completesAMissingTotalOrMissingUnitPrice() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nA;2,50;4;\nB;;2;9,00\n");

        assertTrue(parsed.errors().isEmpty(), parsed.errors().toString());
        assertEquals(d("10.00"), parsed.items().get(0).total());
        assertEquals(d("4.50"), parsed.items().get(1).unitPrice());
        assertEquals(2, parsed.warnings().size());
    }

    @Test
    void completesAMissingQuantityWhenThePricesAllowIt() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nA;2,50;;7,50\n");

        assertTrue(parsed.errors().isEmpty());
        assertEquals(d("3"), parsed.items().get(0).quantity());
    }

    @Test
    void reportsEveryBadRowAndStillReadsTheGoodOnes() {
        Parsed parsed = ReceiptCsvParser.parse(
                "Nazwa;Cena;Ilość;Razem\n"
                        + "Dobry;1,00;1;1,00\n"
                        + ";1,00;1;1,00\n"
                        + "Zły;abc;1;1,00\n"
                        + "Zero;1,00;0;0,00\n"
                        + "Bez cen;;1;\n");

        assertEquals(1, parsed.items().size());
        assertEquals(4, parsed.errors().size());
        assertTrue(parsed.errors().get(0).startsWith("Wiersz 3"));
        assertTrue(parsed.errors().get(1).contains("nie jest liczbą"));
    }

    @Test
    void skipsSummaryRowsSoPurchasesAreNotCountedTwice() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nA;1,00;1;1,00\nB;2,00;1;2,00\nSUMA;;;3,00\n");

        assertEquals(2, parsed.items().size());
        assertEquals(d("3.00"), parsed.total());
        assertEquals(1, parsed.warnings().size());
        assertTrue(parsed.warnings().get(0).contains("podsumowania"));
    }

    @Test
    void keepsNegativeLinesAsDiscountsWithAWarning() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\nA;10,00;1;10,00\nRabat;-3,00;1;-3,00\n");

        assertTrue(parsed.errors().isEmpty());
        assertEquals(d("7.00"), parsed.total());
        assertTrue(parsed.warnings().get(0).contains("ujemna"));
    }

    @Test
    void ignoresTheByteOrderMarkAndBlankLinesAndKeepsLineNumbers() {
        Parsed parsed = ReceiptCsvParser.parse("﻿Nazwa;Cena;Ilość;Razem\n\nA;1,00;1;1,00\n\nB;;;\n");

        assertEquals(3, parsed.items().get(0).line());
        assertEquals(1, parsed.errors().size());
        assertTrue(parsed.errors().get(0).startsWith("Wiersz 5"));
    }

    @Test
    void keepsSeparatorsInsideQuotedNames() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\n\"Szynka; wędzona\";9,99;1;9,99\n");

        assertEquals("Szynka; wędzona", parsed.items().get(0).name());
    }

    @Test
    void rejectsFilesItCannotRead() {
        assertThrows(IllegalArgumentException.class, () -> ReceiptCsvParser.parse(""));
        assertThrows(IllegalArgumentException.class, () -> ReceiptCsvParser.parse("   \n \n"));
        assertThrows(IllegalArgumentException.class, () -> ReceiptCsvParser.parse("tylko jedna kolumna\ninna"));
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class,
                () -> ReceiptCsvParser.parse("Foo;Bar;Baz;Qux\nA;1;1;1\n"));
        assertTrue(unknown.getMessage().contains("nagłówków"));
    }

    @Test
    void reportsAnEmptyListWhenThereIsOnlyAHeader() {
        Parsed parsed = ReceiptCsvParser.parse("Nazwa;Cena;Ilość;Razem\n");

        assertTrue(parsed.items().isEmpty());
        assertEquals(1, parsed.errors().size());
    }

    @Test
    void refusesMoreItemsThanTheLimit() {
        StringBuilder text = new StringBuilder("Nazwa;Cena;Ilość;Razem\n");
        for (int i = 0; i < ReceiptCsvParser.MAX_ITEMS + 5; i++) {
            text.append("P").append(i).append(";1,00;1;1,00\n");
        }
        Parsed parsed = ReceiptCsvParser.parse(text.toString());

        assertEquals(ReceiptCsvParser.MAX_ITEMS, parsed.items().size());
        assertFalse(parsed.errors().isEmpty());
    }
}
