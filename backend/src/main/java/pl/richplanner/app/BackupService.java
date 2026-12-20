package pl.richplanner.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.db.Migrator;

/**
 * Backup and restore of everything the application stores: the database and the instrument pictures.
 *
 * <p>A backup is one ZIP file ({@code manifest.json}, {@code richplanner.db}, {@code instrument-images/*}).
 * The database copy is made with SQLite's {@code VACUUM INTO}, which is consistent even while the app runs.
 * Restoring never touches live files directly: the backup is checked and unpacked into a staging folder,
 * and the swap happens at the next start of the backend ({@link #applyPending}), which first keeps the
 * current data in {@code backups-auto}.
 */
public final class BackupService {

    public static final int FORMAT = 1;

    private static final String MANIFEST = "manifest.json";
    private static final String DB_NAME = "richplanner.db";
    private static final String IMAGES = "instrument-images";
    private static final String PENDING = "restore-pending";
    private static final String SAFETY_FOLDER = "backups-auto";
    private static final int KEEP_SAFETY_COPIES = 5;
    private static final String READY = "READY";
    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final long MAX_IMAGE_BYTES = 8L * 1024 * 1024;
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    /** What a backup holds. */
    public record Info(Instant createdAt, String appVersion, int schemaVersion, int images, long databaseBytes) {}

    private final Database database;
    private final Path dataDir;
    private final String appVersion;
    private final Clock clock;
    private final ObjectMapper mapper = new ObjectMapper();

    public BackupService(Database database, Path dataDir, String appVersion, Clock clock) {
        this.database = database;
        this.dataDir = dataDir.toAbsolutePath().normalize();
        this.appVersion = appVersion;
        this.clock = clock;
    }

    // ---- create ----

    public Info create(Path target) {
        Path file = target.toAbsolutePath().normalize();
        if (!file.getFileName().toString().toLowerCase().endsWith(".zip")) {
            throw new IllegalArgumentException("Plik kopii zapasowej musi mieć rozszerzenie .zip.");
        }
        if (file.getParent() == null || !Files.isDirectory(file.getParent())) {
            throw new IllegalArgumentException("Folder docelowy nie istnieje.");
        }
        Path work = null;
        Path part = file.resolveSibling(file.getFileName() + ".part");
        try {
            Files.createDirectories(dataDir);
            work = Files.createTempDirectory(dataDir, "backup-");
            Path snapshot = work.resolve(DB_NAME);
            String sql = "VACUUM INTO '" + snapshot.toString().replace("'", "''") + "'";
            database.withConnection(connection -> {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(sql);
                }
                return null;
            });
            int schema = database.withConnection(Migrator::currentVersion);
            Path imagesDir = dataDir.resolve(IMAGES);
            int images = 0;
            Instant now = clock.instant();

            try (OutputStream out = Files.newOutputStream(part); ZipOutputStream zip = new ZipOutputStream(out)) {
                Map<String, Object> manifest = new LinkedHashMap<>();
                manifest.put("format", FORMAT);
                manifest.put("app", "RichPlanner");
                manifest.put("appVersion", appVersion);
                manifest.put("schemaVersion", schema);
                manifest.put("createdAt", now.toString());
                put(zip, MANIFEST, mapper.writeValueAsBytes(manifest));
                zip.putNextEntry(new ZipEntry(DB_NAME));
                Files.copy(snapshot, zip);
                zip.closeEntry();
                if (Files.isDirectory(imagesDir)) {
                    try (Stream<Path> list = Files.list(imagesDir)) {
                        for (Path image : (Iterable<Path>) list.filter(Files::isRegularFile)::iterator) {
                            zip.putNextEntry(new ZipEntry(IMAGES + "/" + image.getFileName()));
                            Files.copy(image, zip);
                            zip.closeEntry();
                            images++;
                        }
                    }
                }
            }
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return new Info(now, appVersion, schema, images, Files.size(snapshot));
        } catch (IOException e) {
            throw new IllegalArgumentException("Nie udało się zapisać kopii zapasowej: " + e.getMessage());
        } finally {
            deleteQuietly(part);
            deleteTree(work);
        }
    }

    /**
     * Writes a backup into {@code backups-auto} under a name that starts with the given prefix (for example
     * {@code "before-update-"}) and keeps only the newest few copies that share that prefix.
     * Returns the file written.
     */
    public Path createSafetyCopy(String prefix) {
        if (prefix == null || !prefix.matches("[a-z]+(-[a-z]+)*-")) {
            throw new IllegalArgumentException("Nieprawidłowy rodzaj kopii awaryjnej.");
        }
        Path folder;
        try {
            folder = Files.createDirectories(dataDir.resolve(SAFETY_FOLDER));
        } catch (IOException e) {
            throw new IllegalArgumentException("Nie można utworzyć folderu kopii awaryjnych: " + e.getMessage());
        }
        Path file = folder.resolve(prefix + STAMP.format(clock.instant()) + ".zip");
        create(file);
        pruneSafetyCopies(folder, prefix);
        return file;
    }

    private static void pruneSafetyCopies(Path folder, String prefix) {
        try (Stream<Path> list = Files.list(folder)) {
            java.util.List<Path> copies = list
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().startsWith(prefix)
                            && path.getFileName().toString().endsWith(".zip"))
                    .sorted(java.util.Comparator.comparing((Path path) -> path.getFileName().toString()).reversed())
                    .toList();
            for (int i = KEEP_SAFETY_COPIES; i < copies.size(); i++) {
                Files.deleteIfExists(copies.get(i));
            }
        } catch (IOException ignored) {
            // old copies simply stay
        }
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
        zip.closeEntry();
    }

    // ---- inspect ----

    /** Checks that the file is a RichPlanner backup this version can restore, without changing anything. */
    public Info inspect(Path backup) {
        Path file = backup.toAbsolutePath().normalize();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            int images = 0;
            long total = 0;
            long dbBytes = -1;
            ZipEntry manifestEntry = null;
            for (var entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()) {
                    if (!name.equals(IMAGES + "/")) {
                        throw unsafe();
                    }
                    continue;
                }
                if (name.equals(MANIFEST)) {
                    manifestEntry = entry;
                } else if (name.equals(DB_NAME)) {
                    dbBytes = entry.getSize();
                } else if (isImageEntry(name)) {
                    images++;
                } else {
                    throw unsafe();
                }
                total += Math.max(0, entry.getSize());
            }
            if (manifestEntry == null || dbBytes < 0) {
                throw notABackup();
            }
            if (total > MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException("Kopia zapasowa jest zbyt duża.");
            }
            JsonNode manifest = readManifest(zip, manifestEntry);
            int schema = manifest.path("schemaVersion").asInt(0);
            int current = database.withConnection(Migrator::currentVersion);
            if (manifest.path("format").asInt(0) != FORMAT || !"RichPlanner".equals(manifest.path("app").asText()) || schema < 1) {
                throw notABackup();
            }
            if (schema > current) {
                throw new IllegalArgumentException("Ta kopia pochodzi z nowszej wersji aplikacji (baza v" + schema
                        + ", a ta wersja zna v" + current + "). Zaktualizuj aplikację, żeby ją odtworzyć.");
            }
            Instant createdAt;
            try {
                createdAt = Instant.parse(manifest.path("createdAt").asText());
            } catch (RuntimeException e) {
                throw notABackup();
            }
            return new Info(createdAt, manifest.path("appVersion").asText(""), schema, images, dbBytes);
        } catch (IOException e) {
            throw notABackup();
        }
    }

    private JsonNode readManifest(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] bytes = in.readNBytes(MAX_MANIFEST_BYTES + 1);
            if (bytes.length > MAX_MANIFEST_BYTES) {
                throw notABackup();
            }
            return mapper.readTree(new String(bytes, StandardCharsets.UTF_8));
        }
    }

    private static boolean isImageEntry(String name) {
        if (!name.startsWith(IMAGES + "/")) {
            return false;
        }
        String file = name.substring(IMAGES.length() + 1);
        return !file.isEmpty() && !file.contains("/") && !file.contains("\\") && !file.contains("..")
                && !file.startsWith(".") && !file.contains(":");
    }

    private static IllegalArgumentException unsafe() {
        return new IllegalArgumentException("Plik kopii zapasowej zawiera niedozwolone elementy, więc go nie odtwarzam.");
    }

    private static IllegalArgumentException notABackup() {
        return new IllegalArgumentException("To nie jest poprawny plik kopii zapasowej RichPlanner.");
    }

    // ---- restore ----

    /**
     * Validates the backup and unpacks it into the staging folder. The data is replaced at the next start of
     * the backend, so nothing live changes here. Returns what will be restored.
     */
    public Info stageRestore(Path backup) {
        Info info = inspect(backup);
        Path pending = dataDir.resolve(PENDING);
        deleteTree(pending);
        try (ZipFile zip = new ZipFile(backup.toAbsolutePath().normalize().toFile())) {
            Files.createDirectories(pending);
            long[] budget = {MAX_TOTAL_BYTES};
            for (var entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || name.equals(MANIFEST)) {
                    continue;
                }
                Path out = pending.resolve(name).normalize();
                if (!out.startsWith(pending)) {
                    throw unsafe();
                }
                Files.createDirectories(out.getParent());
                long limit = name.equals(DB_NAME) ? MAX_TOTAL_BYTES : MAX_IMAGE_BYTES;
                try (InputStream in = zip.getInputStream(entry); OutputStream outStream = Files.newOutputStream(out)) {
                    copyLimited(in, outStream, Math.min(limit, budget[0]), budget);
                }
            }
            verifyDatabase(pending.resolve(DB_NAME), info.schemaVersion());
            Files.writeString(pending.resolve(READY), "1");
            return info;
        } catch (IOException e) {
            deleteTree(pending);
            throw new IllegalArgumentException("Nie udało się rozpakować kopii zapasowej: " + e.getMessage());
        } catch (RuntimeException e) {
            deleteTree(pending);
            throw e;
        }
    }

    private static void copyLimited(InputStream in, OutputStream out, long limit, long[] budget) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long written = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            written += read;
            if (written > limit) {
                throw new IOException("plik w kopii jest większy, niż dopuszczalne");
            }
            out.write(buffer, 0, read);
        }
        budget[0] -= written;
    }

    private static void verifyDatabase(Path db, int expectedSchema) {
        if (!Files.isRegularFile(db)) {
            throw notABackup();
        }
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db); Statement statement = connection.createStatement()) {
            try (ResultSet check = statement.executeQuery("PRAGMA integrity_check")) {
                if (!check.next() || !"ok".equals(check.getString(1))) {
                    throw new IllegalArgumentException("Baza w kopii zapasowej jest uszkodzona, więc jej nie odtwarzam.");
                }
            }
            try (ResultSet version = statement.executeQuery("SELECT MAX(version) FROM schema_migrations")) {
                if (!version.next() || version.getInt(1) != expectedSchema) {
                    throw new IllegalArgumentException("Wersja bazy w kopii nie zgadza się z jej opisem, więc jej nie odtwarzam.");
                }
            }
        } catch (SQLException e) {
            throw new IllegalArgumentException("Baza w kopii zapasowej jest uszkodzona albo nieczytelna, więc jej nie odtwarzam.");
        }
    }

    /**
     * Called before the database is opened. If a restore is staged, the current data is moved to
     * {@code backups-auto} and the staged data takes its place. Returns whether data was replaced.
     * A failure leaves the existing data in place and the staging folder marked as failed.
     */
    public static boolean applyPending(Path dataDirectory, Clock clock) {
        Path dir = dataDirectory.toAbsolutePath().normalize();
        Path pending = dir.resolve(PENDING);
        if (!Files.exists(pending.resolve(READY))) {
            return false;
        }
        Path live = dir.resolve(DB_NAME);
        Path safety = dir.resolve("backups-auto").resolve("before-restore-" + STAMP.format(clock.instant()));
        boolean liveMoved = false;
        try {
            Files.createDirectories(safety);
            for (String suffix : new String[] {"", "-wal", "-shm"}) {
                Path file = dir.resolve(DB_NAME + suffix);
                if (Files.exists(file)) {
                    Files.move(file, safety.resolve(DB_NAME + suffix));
                    liveMoved = liveMoved || suffix.isEmpty();
                }
            }
            Files.move(pending.resolve(DB_NAME), live);
            Path images = dir.resolve(IMAGES);
            if (Files.isDirectory(images)) {
                Files.move(images, safety.resolve(IMAGES));
            }
            if (Files.isDirectory(pending.resolve(IMAGES))) {
                Files.move(pending.resolve(IMAGES), images);
            }
            deleteTree(pending);
            return true;
        } catch (IOException e) {
            System.err.println("Restore failed, keeping the current data: " + e.getMessage());
            try {
                if (liveMoved && !Files.exists(live) && Files.exists(safety.resolve(DB_NAME))) {
                    Files.move(safety.resolve(DB_NAME), live);
                }
                Files.deleteIfExists(pending.resolve(READY));
                Files.writeString(pending.resolve("FAILED.txt"), String.valueOf(e.getMessage()));
            } catch (IOException ignored) {
                // nothing more can be done; the safety copy is still on disk
            }
            return false;
        }
    }

    // ---- files ----

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // best effort
        }
    }

    private static void deleteTree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(BackupService::deleteQuietly);
        } catch (IOException ignored) {
            // best effort
        }
    }
}