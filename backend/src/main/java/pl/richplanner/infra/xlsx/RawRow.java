package pl.richplanner.infra.xlsx;

/**
 * One sheet row as plain values: {@code String}, {@code Double} or {@code null} for an empty cell.
 *
 * @param number 1-based row number as shown in Excel
 */
record RawRow(int number, Object[] cells) {

    Object cell(int index) {
        return index >= 0 && index < cells.length ? cells[index] : null;
    }
}
