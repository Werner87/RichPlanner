package pl.richplanner.infra.xlsx;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import pl.richplanner.domain.Rounding;

/** Typed access to raw cell values. Required readers throw {@link CellFormatException} on bad data. */
final class CellValues {

    private CellValues() {}

    /** Text of a cell; numbers are rendered without exponent or trailing ".0". Null for an empty cell. */
    static String text(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Double number) {
            BigDecimal decimal = BigDecimal.valueOf(number);
            return number == Math.rint(number)
                    ? decimal.setScale(0, RoundingMode.HALF_UP).toPlainString()
                    : decimal.toPlainString();
        }
        return value.toString();
    }

    static String requiredText(Object value, String label) {
        String text = text(value);
        if (text == null) {
            throw new CellFormatException("Brak wartości w kolumnie " + label);
        }
        return text;
    }

    /** Exact decimal as written in the sheet (volumes, prices, rates). */
    static BigDecimal decimal(Object value, String label) {
        BigDecimal decimal = optionalDecimal(value, label);
        if (decimal == null) {
            throw new CellFormatException("Brak liczby w kolumnie " + label);
        }
        return decimal;
    }

    static BigDecimal optionalDecimal(Object value, String label) {
        if (value == null) {
            return null;
        }
        if (value instanceof Double number) {
            return BigDecimal.valueOf(number);
        }
        try {
            return new BigDecimal(value.toString().strip().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new CellFormatException("Nieprawidłowa liczba w kolumnie " + label + ": '" + value + "'");
        }
    }

    /** Money rounded to grosz, so that floating-point noise like 2.479999999999791 disappears. */
    static BigDecimal money(Object value, String label) {
        return Rounding.money(decimal(value, label));
    }

    static BigDecimal optionalMoney(Object value, String label) {
        BigDecimal decimal = optionalDecimal(value, label);
        return decimal == null ? null : Rounding.money(decimal);
    }

    static Instant instant(Object value, String label) {
        if (value instanceof Double number) {
            return ExcelDates.toInstant(number);
        }
        throw new CellFormatException("Oczekiwano daty w kolumnie " + label + ", jest: " + value);
    }

    static Instant optionalInstant(Object value, String label) {
        return value == null ? null : instant(value, label);
    }
}
