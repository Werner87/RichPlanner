package pl.richplanner.infra.xlsx;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Small synthetic reports that mimic the layout of real XTB exports (sheet names, metadata block,
 * header rows, Total and Profit/loss rows, product naming quirks). No real account data is used.
 */
public final class ReportFixtures {

    private static final String[] CLOSED_HEADER = {
        "Instrument", "Ticker", "Category", "Type", "Volume", "Open Price", "Open Time (UTC)", "Close Price",
        "Close Time (UTC)", "Product", "Profit/Loss", "Gross Profit", "Purchase Value", "Sale Value", "Stop Loss",
        "Take Profit", "Commission", "Margin", "Swap", "Rollover", "Open Conversion Rate", "Close Conversion Rate",
        "Close Origin", "Position ID", "Comment"
    };

    private static final String[] CASH_HEADER = {
        "Type", "Instrument", "Ticker", "Category", "Time", "Amount", "ID", "Comment", "Product", "Position ID"
    };

    private static final String[] OPEN_TABLE_HEADER = {
        "Product", "Instrument/Position", "Ticker", "Category", "Type", "Volume", "Value", "Current price",
        "Open price", "Open time (UTC)", "Stop Loss", "Take Profit", "Net Profit %", "Net Profit", "Gross Profit",
        "Margin", "Open Commission", "Swap", "Rollover"
    };

    private ReportFixtures() {}

    /** Main-account report with two products. The cash total is a parameter so tests can break it. */
    public static byte[] plnReport(String firstOperationType, double cashTotal) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet closed = wb.createSheet("Closed Positions");
            meta(closed, 10000001.0, "Closed Positions");
            put(closed, 5, (Object[]) CLOSED_HEADER);
            put(closed, 6, "MSCI ACWI", "ISAC.UK", "ETF", "BUY", 0.2, 100.0, 45965.5, 110.0,
                    46080.25, "Investment Plans", 1.0, 1.0, 80.0, 77.0, null, null, 0.0, null, null, null,
                    4.0, 3.5, "xStation5", 1.000000001E9, null);
            put(closed, 7, "Profit/loss", null, null, null, null, null, null, null, null, null, 1.0, 1.0);

            Sheet cash = wb.createSheet("Cash Operations");
            meta(cash, 10000001.0, "Cash Operations");
            put(cash, 5, (Object[]) CASH_HEADER);
            put(cash, 6, firstOperationType, null, null, null, 46370.5, 1500.0, 1001.0, "Adyen BLIK deposit", "My Trades");
            put(cash, 7, "IKE deposit", null, null, null, 46370.6, -1000.0, 1002.0, "Transfer out operation",
                    "My Trades");
            put(cash, 8, "Transfer", null, null, null, 46371.0, -500.0, 1003.0, "Transfer from 10000001 to 10000003",
                    "My Trades");
            put(cash, 9, "Transfer", null, null, null, 46371.0, 500.0, 1004.0, "Transfer from 10000001 to 10000003",
                    "Investment Plans");
            put(cash, 10, "Stock purchase", "MSCI ACWI", "ISAC.UK", "ETF", 46372.3, -400.0, 1005.0,
                    "OPEN BUY 2/3.5 @ 100.000", "Investment Plans", 1000000002.0);
            put(cash, 11, "Free funds interest", null, null, null, 46373.0, 0.23, 1006.0, "Free-funds Interest 2026-02",
                    "My Trades");
            put(cash, 12, "Free funds interest tax", null, null, null, 46373.0, -0.05, 1007.0,
                    "Free-funds Interest Tax 2026-02", "My Trades");
            put(cash, 13, "Withdrawal", null, null, null, 46374.0, -50.0, 1008.0, "Withdrawal from 10000001", "My Trades");
            put(cash, 14, "Total", null, null, null, null, cashTotal);

            Sheet open = wb.createSheet("Open Positions");
            meta(open, 10000001.0, "Open Positions");
            put(open, 3, "Data as of report generated", 46376.53026954861);
            put(open, 4, "Product", "Metric", "Amount", "Currency");
            put(open, 5, "My Trades", "Open position value", 0.0, "PLN");
            put(open, 6, "My Trades", "Open position profit", 0.0, "PLN");
            put(open, 7, "Investment Plans", "Open position value", 1200.0, "PLN");
            put(open, 8, "Investment Plans", "Open position profit", 200.0, "PLN");
            put(open, 10, "Note", "Summary values and open positions are shown as of the report generation time");
            put(open, 11, (Object[]) OPEN_TABLE_HEADER);
            put(open, 12, "Investment Plan", "MSCI ACWI", "ISAC.UK", "ETF", null, 3.0, 1200.0, null, 100.0, null,
                    null, null, 20.0, 200.0, 200.0);
            put(open, 13, "Investment Plan", 1000000003.0, "ISAC.UK", null, "BUY", 3.0, 1200.0, 120.0, 100.0,
                    45971.5, null, null, 20.0, 200.0, 200.0);
            return bytes(wb);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** IKE report. Like the real one, its Open Positions sheet carries the main account's number. */
    public static byte[] ikeReport() {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet closed = wb.createSheet("Closed Positions");
            meta(closed, 10000002.0, "Closed Positions");
            put(closed, 5, (Object[]) CLOSED_HEADER);
            put(closed, 6, "Core S&P 500", "CSPX.UK", "ETF", "BUY", 0.4, 700.0, 46043.5, 710.0,
                    46085.25, "IKE", 5.0, 5.0, 1120.0, 994.0, null, null, 0.0, null, null, null, 4.0,
                    3.5, "iOS", 1.000000005E9, null);
            put(closed, 7, "Profit/loss", null, null, null, null, null, null, null, null, null, 5.0, 5.0);

            Sheet cash = wb.createSheet("Cash Operations");
            meta(cash, 10000002.0, "Cash Operations");
            put(cash, 5, (Object[]) CASH_HEADER);
            put(cash, 6, "IKE deposit", null, null, null, 46000.5, 3000.0, 2001.0,
                    "Transfer in operation on account with id 10000002", "IKE");
            put(cash, 7, "Stock purchase", "MSCI ACWI", "ISAC.UK", "ETF", 46001.5, -700.0, 2002.0,
                    "OPEN BUY ISAC.UK 1.0/6.0 @ 110.000", "IKE", 1000000004.0);
            put(cash, 8, "Stock purchase", "MSCI ACWI", "ISAC.UK", "ETF", 46001.4, -1800.0, 2003.0,
                    "OPEN BUY ISAC.UK 5/6.0 @ 110.000", "IKE", 1000000004.0);
            put(cash, 9, "Free funds interest", null, null, null, 46002.0, 0.28, 2004.0, "Free-funds Interest 2026-03",
                    "IKE");
            put(cash, 10, "Total", null, null, null, null, 500.28);

            Sheet open = wb.createSheet("Open Positions");
            meta(open, 10000001.0, "Open Positions");
            put(open, 3, "Data as of report generated", 46376.53026954861);
            put(open, 4, "Product", "Metric", "Amount", "Currency");
            put(open, 5, "IKE", "Open position value", 2800.0);
            put(open, 6, "IKE", "Open position profit", 10.0);
            put(open, 8, "Note", "Summary values and open positions are shown as of the report generation time");
            put(open, 9, (Object[]) OPEN_TABLE_HEADER);
            put(open, 10, "IKE", "MSCI ACWI", "ISAC.UK", "ETF", null, 6.0, 2800.0, null, 110.0, null, null, null,
                    0.4, 10.0, 10.0);
            put(open, 11, "IKE", 1000000004.0, "ISAC.UK", null, "BUY", 6.0, 2800.0, 120.0, 110.0,
                    46374.5, null, null, 0.4, 10.0, 10.0);
            return bytes(wb);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A workbook that has only the Cash Operations sheet. */
    static byte[] cashOnlyReport() {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet cash = wb.createSheet("Cash Operations");
            meta(cash, 10000001.0, "Cash Operations");
            put(cash, 5, (Object[]) CASH_HEADER);
            return bytes(wb);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void meta(Sheet sheet, double account, String title) {
        put(sheet, 1, "Account number", account);
        put(sheet, 2, title);
        put(sheet, 3, "Date from (UTC)", 38718.0);
        put(sheet, 4, "Date to (UTC)", 46376.52716618055);
    }

    /** Writes values into a row; null leaves the cell empty, numbers become numeric cells. */
    private static void put(Sheet sheet, int rowNumber, Object... values) {
        Row row = sheet.getRow(rowNumber - 1);
        if (row == null) {
            row = sheet.createRow(rowNumber - 1);
        }
        for (int i = 0; i < values.length; i++) {
            Object value = values[i];
            if (value == null) {
                continue;
            }
            if (value instanceof Number number) {
                row.createCell(i).setCellValue(number.doubleValue());
            } else {
                row.createCell(i).setCellValue(value.toString());
            }
        }
    }

    private static byte[] bytes(XSSFWorkbook workbook) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        workbook.write(out);
        return out.toByteArray();
    }
}
