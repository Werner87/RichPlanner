package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.domain.portfolio.DistributionPolicy;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.domain.portfolio.Replication;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.repo.InstrumentRepository;

class InstrumentCatalogServiceTest {

    @TempDir
    Path dir;

    private Database db;
    private InstrumentCatalogService catalog;
    private long instrumentId;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        catalog = new InstrumentCatalogService(db, dir);
        instrumentId = db.inTransaction(c ->
                new InstrumentRepository().insert(c, "ISAC.UK", "MSCI ACWI", "ETF", null, "USD").id());
    }

    private static InstrumentDetails details(String isin, String currency, BigDecimal ter) {
        return new InstrumentDetails(isin, currency, DistributionPolicy.ACCUMULATING, Replication.PHYSICAL, ter, "  ");
    }

    @Test
    void savesIsinCurrencyAndFundFacts() {
        Instrument updated = catalog.update(instrumentId, details("ie00b6r52259", "usd", new BigDecimal("0.0020")));

        assertEquals("IE00B6R52259", updated.isin());
        assertEquals("USD", updated.currency());
        assertEquals(DistributionPolicy.ACCUMULATING, updated.distributionPolicy());
        assertEquals(Replication.PHYSICAL, updated.replication());
        assertEquals(new BigDecimal("0.0020"), updated.ter());
        assertNull(updated.notes());
        assertEquals(updated, catalog.find(instrumentId).orElseThrow());
    }

    @Test
    void blankValuesClearOptionalFields() {
        catalog.update(instrumentId, details("IE00B6R52259", "USD", new BigDecimal("0.0020")));

        Instrument cleared = catalog.update(instrumentId,
                new InstrumentDetails(" ", null, null, null, null, null));

        assertNull(cleared.isin());
        assertNull(cleared.currency());
        assertNull(cleared.ter());
    }

    @Test
    void rejectsInvalidInputWithoutChangingAnything() {
        assertThrows(IllegalArgumentException.class, () -> catalog.update(instrumentId, details("US0378331006", "USD", null)));
        assertThrows(IllegalArgumentException.class, () -> catalog.update(instrumentId, details(null, "US", null)));
        assertThrows(IllegalArgumentException.class, () -> catalog.update(instrumentId, details(null, "USD", new BigDecimal("0.5"))));
        assertThrows(IllegalArgumentException.class, () -> catalog.update(instrumentId, details(null, "USD", new BigDecimal("-0.01"))));
        assertThrows(IllegalArgumentException.class, () -> catalog.update(999L, details(null, "USD", null)));

        assertNull(catalog.find(instrumentId).orElseThrow().isin());
    }

    @Test
    void attachesReplacesAndRemovesAPicture() throws IOException {
        Path png = dir.resolve("logo.png");
        Files.write(png, new byte[] {1, 2, 3});
        Path jpg = dir.resolve("logo.JPG");
        Files.write(jpg, new byte[] {4, 5});

        Instrument withPng = catalog.setImage(instrumentId, png);
        Path pngCopy = catalog.imageFile(instrumentId).orElseThrow();
        assertEquals("instrument-" + instrumentId + ".png", withPng.imagePath());
        assertEquals(3, Files.size(pngCopy));

        catalog.setImage(instrumentId, jpg);
        assertFalse(Files.exists(pngCopy));
        assertEquals("instrument-" + instrumentId + ".jpg", catalog.find(instrumentId).orElseThrow().imagePath());

        Path jpgCopy = catalog.imageFile(instrumentId).orElseThrow();
        catalog.clearImage(instrumentId);
        assertFalse(Files.exists(jpgCopy));
        assertTrue(catalog.imageFile(instrumentId).isEmpty());
        assertNull(catalog.find(instrumentId).orElseThrow().imagePath());
    }

    @Test
    void rejectsUnsupportedOrOversizedPictures() throws IOException {
        Path text = dir.resolve("note.txt");
        Files.writeString(text, "x");
        Path huge = dir.resolve("huge.png");
        Files.write(huge, new byte[2 * 1024 * 1024 + 1]);

        assertThrows(IllegalArgumentException.class, () -> catalog.setImage(instrumentId, text));
        assertThrows(IllegalArgumentException.class, () -> catalog.setImage(instrumentId, huge));
        assertTrue(catalog.imageFile(instrumentId).isEmpty());
    }
}
