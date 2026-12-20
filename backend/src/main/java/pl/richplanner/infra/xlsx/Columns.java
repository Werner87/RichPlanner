package pl.richplanner.infra.xlsx;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Column lookup by header name (case-insensitive). Header positions are never assumed. */
final class Columns {

    private static final int MAX_HEADER_SCAN_ROWS = 40;

    private final Map<String, Integer> index = new HashMap<>();

    private Columns(RawRow header) {
        for (int i = 0; i < header.cells().length; i++) {
            if (header.cell(i) instanceof String name) {
                index.putIfAbsent(name.strip().toLowerCase(Locale.ROOT), i);
            }
        }
    }

    /** A located header row together with its column map. */
    record Header(RawRow row, Columns columns) {}

    /** Finds the first row (within the top of the sheet) that contains all required header names. */
    static Optional<Header> find(SheetGrid grid, List<String> required) {
        int scanned = 0;
        for (RawRow row : grid.rows()) {
            if (scanned++ >= MAX_HEADER_SCAN_ROWS) {
                break;
            }
            Columns columns = new Columns(row);
            if (columns.missing(required).isEmpty()) {
                return Optional.of(new Header(row, columns));
            }
        }
        return Optional.empty();
    }

    List<String> missing(List<String> required) {
        List<String> missing = new ArrayList<>();
        for (String name : required) {
            if (!index.containsKey(name)) {
                missing.add(name);
            }
        }
        return missing;
    }

    /** Raw value of the named column in a row, or null if the column does not exist or is empty. */
    Object get(RawRow row, String name) {
        Integer position = index.get(name);
        return position == null ? null : row.cell(position);
    }
}
