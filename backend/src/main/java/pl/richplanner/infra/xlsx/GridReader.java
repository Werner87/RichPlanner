package pl.richplanner.infra.xlsx;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** The only place that touches Apache POI: turns an XLSX file into plain grids. */
final class GridReader {

    private GridReader() {}

    static List<SheetGrid> read(byte[] content) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            List<SheetGrid> grids = new ArrayList<>();
            for (Sheet sheet : workbook) {
                grids.add(readSheet(sheet));
            }
            return grids;
        } catch (IOException | RuntimeException e) {
            throw new ReportFormatException("Nie można odczytać pliku jako raportu XLSX: " + e.getMessage(), e);
        }
    }

    private static SheetGrid readSheet(Sheet sheet) {
        List<RawRow> rows = new ArrayList<>();
        for (Row row : sheet) {
            int width = Math.max(row.getLastCellNum(), 0);
            Object[] cells = new Object[width];
            for (int i = 0; i < width; i++) {
                cells[i] = value(row.getCell(i));
            }
            rows.add(new RawRow(row.getRowNum() + 1, cells));
        }
        return new SheetGrid(sheet.getSheetName(), rows);
    }

    private static Object value(Cell cell) {
        if (cell == null) {
            return null;
        }
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) {
            type = cell.getCachedFormulaResultType();
        }
        return switch (type) {
            case STRING -> {
                String text = cell.getStringCellValue().strip();
                yield text.isEmpty() ? null : text;
            }
            case NUMERIC -> cell.getNumericCellValue();
            default -> null;
        };
    }
}
