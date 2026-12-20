package pl.richplanner.app;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import pl.richplanner.domain.portfolio.Instrument;
import pl.richplanner.domain.portfolio.Isin;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.repo.InstrumentRepository;

/**
 * The user's catalogue of instruments: ISIN, quote currency, fund facts and a picture per instrument.
 *
 * <p>Invalid input raises {@link IllegalArgumentException} with a message fit to show to the user.
 * The currency is the one the instrument is quoted in (e.g. USD for ISAC.UK); valuations stay in PLN,
 * and exchange rates already stored keep the pair they were saved under.
 */
public final class InstrumentCatalogService {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final BigDecimal MAX_TER = new BigDecimal("0.10");
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp", "gif");
    private static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;

    private final Database database;
    private final Path imagesDir;
    private final InstrumentRepository instruments = new InstrumentRepository();

    /** @param dataDir application data folder; pictures are kept in its {@code instrument-images} subfolder */
    public InstrumentCatalogService(Database database, Path dataDir) {
        this.database = database;
        this.imagesDir = dataDir.resolve("instrument-images").toAbsolutePath().normalize();
    }

    public List<Instrument> list() {
        return database.withConnection(instruments::findAll);
    }

    public Optional<Instrument> find(long id) {
        return database.withConnection(connection -> instruments.findById(connection, id));
    }

    public Instrument update(long id, InstrumentDetails details) {
        String isin = blankToNull(details.isin()) == null ? null : Isin.parse(details.isin()).value();
        String currency = normalizeCurrency(details.currency());
        BigDecimal ter = details.ter();
        if (ter != null && (ter.signum() < 0 || ter.compareTo(MAX_TER) > 0)) {
            throw new IllegalArgumentException("TER musi mieścić się w zakresie 0–10% (podaj ułamek, np. 0.0020).");
        }
        String notes = blankToNull(details.notes());

        return database.inTransaction(connection -> {
            Instrument current = instruments.findById(connection, id)
                    .orElseThrow(() -> new IllegalArgumentException("Nie ma instrumentu o numerze " + id));
            Instrument updated = new Instrument(current.id(), current.ticker(), current.name(), current.category(),
                    isin, currency, details.distributionPolicy(), details.replication(), ter, current.imagePath(), notes);
            instruments.update(connection, updated);
            return updated;
        });
    }

    /** Copies a picture into the application folder and attaches it to the instrument. */
    public Instrument setImage(long id, Path source) throws IOException {
        String extension = extensionOf(source);
        if (!IMAGE_EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("Obsługiwane obrazy: " + IMAGE_EXTENSIONS);
        }
        if (Files.size(source) > MAX_IMAGE_BYTES) {
            throw new IllegalArgumentException("Obraz jest zbyt duży (maksymalnie 2 MB).");
        }
        Instrument current = find(id)
                .orElseThrow(() -> new IllegalArgumentException("Nie ma instrumentu o numerze " + id));

        String fileName = "instrument-" + id + "." + extension;
        Files.createDirectories(imagesDir);
        Files.copy(source, imagesDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
        database.runInTransaction(connection -> instruments.updateImage(connection, id, fileName));

        if (current.imagePath() != null && !current.imagePath().equals(fileName)) {
            Files.deleteIfExists(imagesDir.resolve(current.imagePath()));
        }
        return find(id).orElseThrow();
    }

    public void clearImage(long id) throws IOException {
        Instrument current = find(id)
                .orElseThrow(() -> new IllegalArgumentException("Nie ma instrumentu o numerze " + id));
        database.runInTransaction(connection -> instruments.updateImage(connection, id, null));
        if (current.imagePath() != null) {
            Files.deleteIfExists(imagesDir.resolve(current.imagePath()));
        }
    }

    /** The picture file of an instrument, if it has one and the file still exists. */
    public Optional<Path> imageFile(long id) {
        return find(id)
                .map(Instrument::imagePath)
                .map(imagesDir::resolve)
                .map(Path::normalize)
                .filter(path -> path.startsWith(imagesDir))
                .filter(Files::isRegularFile);
    }

    private static String normalizeCurrency(String currency) {
        String trimmed = blankToNull(currency);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(upper).matches()) {
            throw new IllegalArgumentException("Waluta musi mieć 3 litery, np. USD, EUR, PLN: " + currency);
        }
        return upper;
    }

    private static String extensionOf(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
