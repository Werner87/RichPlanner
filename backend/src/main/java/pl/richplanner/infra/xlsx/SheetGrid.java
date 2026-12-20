package pl.richplanner.infra.xlsx;

import java.util.List;

/** A sheet read into memory. Rows that do not exist in the file are absent from the list. */
record SheetGrid(String name, List<RawRow> rows) {}
