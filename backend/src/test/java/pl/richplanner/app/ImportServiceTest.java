package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.domain.portfolio.ImportBatch;
import pl.richplanner.domain.portfolio.ImportStatus;
import pl.richplanner.infra.db.DataAccessException;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.db.Jdbc;
import pl.richplanner.infra.repo.ImportBatchRepository;
import pl.richplanner.infra.xlsx.ReportFiles;
import pl.richplanner.infra.xlsx.ReportFixtures;
import pl.richplanner.infra.xlsx.XtbReportParser;

class ImportServiceTest {

    @TempDir
    Path dir;

    private Database db;
    private ImportService service;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        service = new ImportService(db, new XtbReportParser(),
                Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC));
    }

    private static ReportFiles.ReportFile file(String name, byte[] content) {
        return ReportFiles.of(name, content);
    }

    /** Same content as {@code name} but a different hash, i.e. a different report file with overlapping data. */
    private static ReportFiles.ReportFile overlapping(String name, byte[] content) {
        return new ReportFiles.ReportFile(name, content, "different-" + name);
    }

    private String text(String sql) {
        return db.withConnection(c -> Jdbc.<String>query(c, sql, row -> row.getString(1)).get(0));
    }

    private long number(String sql) {
        return db.withConnection(c -> Jdbc.<Long>query(c, sql, row -> row.getLong(1)).get(0));
    }

    private long count(String table) {
        return number("SELECT COUNT(*) FROM " + table);
    }

    private ImportResult importFile(ReportFiles.ReportFile file) {
        FilePreview preview = service.preview(file);
        return service.commit(preview, ImportOptions.defaultsFor(preview));
    }

    @Test
    void previewDescribesWhatWouldHappenWithoutChangingAnything() {
        FilePreview preview = service.preview(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        assertTrue(preview.canImport(), preview.issues().toString());
        assertEquals("PLN", preview.reportLabel());
        assertEquals(8, preview.newOperations());
        assertEquals(0, preview.duplicateOperations());
        assertFalse(preview.accountKnown());
        assertFalse(preview.alreadyImported());
        assertEquals(0L, count("account"));
        assertEquals(0L, count("import_batch"));
    }

    @Test
    void importsMainAccountReport() {
        ImportResult result = importFile(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        assertEquals(8, result.operationsAdded());
        assertEquals(0, result.operationsSkipped());
        assertEquals(1L, count("account"));
        assertEquals(2L, count("product"));
        assertEquals(8L, count("cash_operation"));
        assertEquals(2L, count("position_lot"));
        assertEquals(1L, count("position_snapshot"));
        assertEquals(1L, count("cash_snapshot"));
        assertEquals("50.18", text("SELECT balance FROM cash_snapshot"));
        assertEquals("USD", text("SELECT currency FROM instrument WHERE ticker = 'ISAC.UK'"));
    }

    @Test
    void storesLotVolumesIncludingPartiallyAndFullyClosedPositions() {
        importFile(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        assertEquals("3.0",
                text("SELECT volume FROM position_lot WHERE xtb_position_id = '1000000003'"));
        assertEquals("0.2",
                text("SELECT volume FROM position_lot WHERE xtb_position_id = '1000000001'"));
        assertEquals("0.2",
                text("SELECT closed_volume FROM position_lot WHERE xtb_position_id = '1000000001'"));
    }

    @Test
    void keepsExchangeRatesFromTheReportAndTheOneImpliedByTheValuation() {
        importFile(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        assertEquals(2L, number("SELECT COUNT(*) FROM fx_rate WHERE source = 'REPORT'"));
        BigDecimal implied = new BigDecimal(
                text("SELECT rate FROM fx_rate WHERE source = 'IMPLIED' AND pair = 'USDPLN'"));
        // 1200.00 / (3.0 * 120.0)
        assertTrue(implied.compareTo(new BigDecimal("3.32")) > 0 && implied.compareTo(new BigDecimal("3.34")) < 0,
                implied.toPlainString());
    }

    @Test
    void sameFileCannotBeImportedTwice() {
        byte[] pln = ReportFixtures.plnReport("Deposit", 50.18);
        importFile(file("PLN_10000001.xlsx", pln));

        FilePreview again = service.preview(file("PLN_10000001.xlsx", pln));

        assertTrue(again.alreadyImported());
        assertFalse(again.canImport());
        assertThrows(ImportRejectedException.class, () -> service.commit(again, ImportOptions.defaultsFor(again)));
        assertEquals(8L, count("cash_operation"));
        assertEquals(1L, count("import_batch"));
    }

    @Test
    void overlappingReportSkipsKnownOperationsAndAddsANewValuation() {
        byte[] pln = ReportFixtures.plnReport("Deposit", 50.18);
        importFile(file("PLN_10000001.xlsx", pln));

        FilePreview preview = service.preview(overlapping("PLN_second.xlsx", pln));
        assertTrue(preview.accountKnown());
        assertEquals(0, preview.newOperations());
        assertEquals(8, preview.duplicateOperations());

        ImportResult result = service.commit(preview, ImportOptions.defaultsFor(preview));

        assertEquals(0, result.operationsAdded());
        assertEquals(8, result.operationsSkipped());
        assertEquals(8L, count("cash_operation"));
        assertEquals(2L, count("position_lot"));
        assertEquals(2L, count("position_snapshot"));
        assertEquals(2L, count("import_batch"));
        assertEquals(1L, count("account"));
    }

    @Test
    void operationStoredWithDifferentAmountBlocksTheImport() {
        byte[] pln = ReportFixtures.plnReport("Deposit", 50.18);
        importFile(file("PLN_10000001.xlsx", pln));
        db.runInTransaction(c -> Jdbc.update(c, "UPDATE cash_operation SET amount = '999.00' WHERE xtb_op_id = '1001'"));

        FilePreview preview = service.preview(overlapping("PLN_second.xlsx", pln));

        assertFalse(preview.canImport());
        assertThrows(ImportRejectedException.class, () -> service.commit(preview, ImportOptions.defaultsFor(preview)));
        assertEquals(1L, count("import_batch"));
    }

    @Test
    void reportWithErrorsIsRefusedAndNothingIsSaved() {
        FilePreview preview = service.preview(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Dividend", 50.18)));

        assertFalse(preview.canImport());
        assertThrows(ImportRejectedException.class, () -> service.commit(preview, ImportOptions.defaultsFor(preview)));
        assertEquals(0L, count("account"));
        assertEquals(0L, count("cash_operation"));
    }

    @Test
    void unreadableFileGivesAPreviewWithAnErrorInsteadOfCrashing() {
        FilePreview preview = service.preview(file("PLN_bad.xlsx", "not a workbook".getBytes()));

        assertFalse(preview.canImport());
        assertFalse(preview.issues().isEmpty());
    }

    @Test
    void failureInTheMiddleRollsBackTheWholeImport() {
        db.runInTransaction(c -> Jdbc.update(c,
                "CREATE TRIGGER block_snapshots BEFORE INSERT ON position_snapshot "
                        + "BEGIN SELECT RAISE(ABORT, 'boom'); END"));
        FilePreview preview = service.preview(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        assertThrows(DataAccessException.class, () -> service.commit(preview, ImportOptions.defaultsFor(preview)));

        assertEquals(0L, count("account"));
        assertEquals(0L, count("product"));
        assertEquals(0L, count("instrument"));
        assertEquals(0L, count("cash_operation"));
        assertEquals(0L, count("position_lot"));
        assertEquals(0L, count("import_batch"));

        db.runInTransaction(c -> Jdbc.update(c, "DROP TRIGGER block_snapshots"));
        assertEquals(8, service.commit(preview, ImportOptions.defaultsFor(preview)).operationsAdded());
    }

    @Test
    void failedAttemptOnKnownAccountIsRecordedInHistoryWithoutTouchingData() {
        byte[] pln = ReportFixtures.plnReport("Deposit", 50.18);
        importFile(file("PLN_10000001.xlsx", pln));
        db.runInTransaction(c -> Jdbc.update(c,
                "CREATE TRIGGER block_snapshots BEFORE INSERT ON position_snapshot "
                        + "BEGIN SELECT RAISE(ABORT, 'boom'); END"));
        FilePreview preview = service.preview(overlapping("PLN_second.xlsx", pln));

        assertThrows(DataAccessException.class, () -> service.commit(preview, ImportOptions.defaultsFor(preview)));

        List<ImportBatch> history = db.withConnection(c -> new ImportBatchRepository().findAll(c));
        assertEquals(2, history.size());
        assertEquals(ImportStatus.FAILED, history.get(0).status());
        assertEquals(1L, count("position_snapshot"));
        assertEquals(1L, count("cash_snapshot"));
    }

    @Test
    void importsBothReportsFromAZipAndKeepsHistory() throws IOException {
        Path zip = dir.resolve("10000001_2006-01-01_2026-12-20.zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream archive = new ZipOutputStream(out)) {
            archive.putNextEntry(new ZipEntry("10000001/PLN_10000001_x.xlsx"));
            archive.write(ReportFixtures.plnReport("Deposit", 50.18));
            archive.closeEntry();
            archive.putNextEntry(new ZipEntry("10000001/IKE_10000002_x.xlsx"));
            archive.write(ReportFixtures.ikeReport());
            archive.closeEntry();
        }

        List<FilePreview> previews = service.preview(zip);
        assertEquals(2, previews.size());
        for (FilePreview preview : previews) {
            assertTrue(preview.canImport(), preview.issues().toString());
            service.commit(preview, ImportOptions.defaultsFor(preview));
        }

        assertEquals(2L, count("account"));
        assertEquals("IKE", text("SELECT type FROM account WHERE xtb_number = '10000002'"));
        assertEquals("STANDARD",
                text("SELECT type FROM account WHERE xtb_number = '10000001'"));
        assertEquals(12L, count("cash_operation"));
        List<ImportBatch> history = db.withConnection(c -> new ImportBatchRepository().findAll(c));
        assertEquals(2, history.size());
        assertTrue(history.stream().allMatch(batch -> batch.status() == ImportStatus.COMPLETED));
    }

    @Test
    void sameInstrumentSharedByTwoAccountsIsStoredOnce() {
        importFile(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));
        importFile(file("IKE_10000002.xlsx", ReportFixtures.ikeReport()));

        assertEquals(1L, number("SELECT COUNT(*) FROM instrument WHERE ticker = 'ISAC.UK'"));
        assertEquals(2L, count("cash_snapshot"));
    }

    @Test
    void previewListsInstrumentsWithTheCurrencyTheyWouldGet() {
        FilePreview preview = service.preview(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));

        List<InstrumentChoice> choices = service.instrumentChoices(preview);

        assertEquals(1, choices.size());
        assertEquals("ISAC.UK", choices.get(0).ticker());
        assertEquals("USD", choices.get(0).currency());
        assertTrue(choices.get(0).guessed());
        assertFalse(choices.get(0).existing());
    }

    @Test
    void chosenInstrumentCurrencyOverridesTheGuessForNewInstrumentsOnly() {
        FilePreview preview = service.preview(file("PLN_10000001.xlsx", ReportFixtures.plnReport("Deposit", 50.18)));
        ImportOptions defaults = ImportOptions.defaultsFor(preview);

        service.commit(preview, new ImportOptions(defaults.accountType(), defaults.accountName(), java.util.Map.of("ISAC.UK", "EUR")));

        assertEquals("EUR", text("SELECT currency FROM instrument WHERE ticker = 'ISAC.UK'"));

        FilePreview ike = service.preview(file("IKE_10000002.xlsx", ReportFixtures.ikeReport()));
        List<InstrumentChoice> choices = service.instrumentChoices(ike);
        assertTrue(choices.stream().filter(c -> c.ticker().equals("ISAC.UK")).allMatch(InstrumentChoice::existing));
        service.commit(ike, new ImportOptions(ImportOptions.defaultsFor(ike).accountType(), "IKE", java.util.Map.of("ISAC.UK", "GBP")));
        assertEquals("EUR", text("SELECT currency FROM instrument WHERE ticker = 'ISAC.UK'"));
    }
}