package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.infra.db.Database;

class BackupServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-20T10:15:30Z"), ZoneOffset.UTC);

    @TempDir
    Path temp;

    private Database open(Path dataDir) {
        return Database.open(dataDir.resolve("richplanner.db"));
    }

    private static void setSetting(Database database, String key, String value) {
        database.runInTransaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "INSERT INTO app_setting (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value")) {
                statement.setString(1, key);
                statement.setString(2, value);
                statement.executeUpdate();
            }
        });
    }

    private static String setting(Database database, String key) {
        return database.withConnection(connection -> {
            try (var statement = connection.prepareStatement("SELECT value FROM app_setting WHERE key = ?")) {
                statement.setString(1, key);
                try (var rows = statement.executeQuery()) {
                    return rows.next() ? rows.getString(1) : null;
                }
            }
        });
    }

    private BackupService service(Database database, Path dataDir) {
        return new BackupService(database, dataDir, "0.1.0", CLOCK);
    }

    @Test
    void backupHoldsDatabaseAndPicturesAndCanBeInspected() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        setSetting(database, "k", "wartość");
        Files.createDirectories(data.resolve("instrument-images"));
        Files.writeString(data.resolve("instrument-images").resolve("a.png"), "png");

        Path file = temp.resolve("kopia.zip");
        BackupService.Info created = service(database, data).create(file);
        BackupService.Info inspected = service(database, data).inspect(file);

        assertTrue(Files.size(file) > 0);
        assertFalse(Files.exists(temp.resolve("kopia.zip.part")), "no temporary file is left behind");
        assertEquals(1, created.images());
        assertEquals(created.schemaVersion(), inspected.schemaVersion());
        assertEquals(1, inspected.images());
        assertEquals(CLOCK.instant(), inspected.createdAt());
        try (var left = Files.list(data)) {
            assertTrue(left.noneMatch(path -> path.getFileName().toString().startsWith("backup-")), "work folder is removed");
        }
    }

    @Test
    void safetyCopyGoesToBackupsAutoAndIsAValidBackup() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        setSetting(database, "k", "wartość");

        Path copy = service(database, data).createSafetyCopy("before-update-");

        assertEquals(data.resolve("backups-auto").toAbsolutePath().normalize(), copy.getParent());
        assertEquals("before-update-20261220-101530.zip", copy.getFileName().toString());
        assertEquals(1, service(database, data).inspect(copy).schemaVersion() >= 1 ? 1 : 0);
    }

    @Test
    void safetyCopiesKeepOnlyTheNewestFivePerKind() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        Path folder = Files.createDirectories(data.resolve("backups-auto"));
        for (int day = 1; day <= 6; day++) {
            Files.writeString(folder.resolve("before-update-2026010" + day + "-000000.zip"), "x");
        }
        Files.writeString(folder.resolve("before-clear-20260101-000000.zip"), "x");

        service(database, data).createSafetyCopy("before-update-");

        try (var list = Files.list(folder)) {
            long updates = list.filter(p -> p.getFileName().toString().startsWith("before-update-")).count();
            assertEquals(5, updates);
        }
        assertFalse(Files.exists(folder.resolve("before-update-20260101-000000.zip")), "the oldest is dropped");
        assertTrue(Files.exists(folder.resolve("before-clear-20260101-000000.zip")), "another kind is not touched");
    }

    @Test
    void safetyCopyRefusesAnUnsafePrefix() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        for (String prefix : new String[] {"../x-", "a/b-", "", "Before-", "no-dash", null}) {
            assertThrows(IllegalArgumentException.class, () -> service(database, data).createSafetyCopy(prefix), String.valueOf(prefix));
        }
    }

    @Test
    void restoreReplacesDataAtNextStartAndKeepsTheOldDataAside() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        setSetting(database, "k", "stare");
        Files.createDirectories(data.resolve("instrument-images"));
        Files.writeString(data.resolve("instrument-images").resolve("a.png"), "old-picture");
        Path file = temp.resolve("kopia.zip");
        service(database, data).create(file);

        setSetting(database, "k", "nowe");
        Files.writeString(data.resolve("instrument-images").resolve("a.png"), "new-picture");
        Files.writeString(data.resolve("instrument-images").resolve("b.png"), "extra");

        BackupService.Info staged = service(database, data).stageRestore(file);
        assertEquals(1, staged.images());
        assertEquals("nowe", setting(database, "k"), "staging alone changes nothing live");
        assertTrue(Files.exists(data.resolve("restore-pending").resolve("READY")));

        assertTrue(BackupService.applyPending(data, CLOCK));

        Database reopened = open(data);
        assertEquals("stare", setting(reopened, "k"));
        assertEquals("old-picture", Files.readString(data.resolve("instrument-images").resolve("a.png")));
        assertFalse(Files.exists(data.resolve("instrument-images").resolve("b.png")));
        assertFalse(Files.exists(data.resolve("restore-pending")));
        Path aside = data.resolve("backups-auto").resolve("before-restore-20261220-101530");
        assertTrue(Files.exists(aside.resolve("richplanner.db")), "the data before the restore is kept");
        assertEquals("new-picture", Files.readString(aside.resolve("instrument-images").resolve("a.png")));
    }

    @Test
    void applyPendingDoesNothingWithoutAStagedRestore() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        setSetting(database, "k", "x");
        assertFalse(BackupService.applyPending(data, CLOCK));
        assertEquals("x", setting(open(data), "k"));
    }

    @Test
    void notABackupIsRejected() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        BackupService service = service(open(data), data);

        Path text = temp.resolve("x.zip");
        Files.writeString(text, "to nie jest zip");
        assertThrows(IllegalArgumentException.class, () -> service.inspect(text));

        Path empty = temp.resolve("empty.zip");
        zip(empty, new String[] {"inne.txt"}, new String[] {"x"});
        assertThrows(IllegalArgumentException.class, () -> service.inspect(empty));
        assertFalse(Files.exists(data.resolve("restore-pending")));
    }

    @Test
    void unsafeEntriesAreRefused() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        BackupService service = service(open(data), data);
        String manifest = "{\"format\":1,\"app\":\"RichPlanner\",\"appVersion\":\"0.1.0\",\"schemaVersion\":1,\"createdAt\":\"2026-01-01T00:00:00Z\"}";

        for (String bad : new String[] {"../evil.txt", "instrument-images/../../evil.png", "instrument-images/sub/x.png", "C:/evil.txt"}) {
            Path file = temp.resolve("bad-" + Math.abs(bad.hashCode()) + ".zip");
            zip(file, new String[] {"manifest.json", "richplanner.db", bad}, new String[] {manifest, "x", "x"});
            assertThrows(IllegalArgumentException.class, () -> service.stageRestore(file), bad);
        }
        assertFalse(Files.exists(temp.resolve("evil.txt")));
        assertFalse(Files.exists(data.resolve("restore-pending")));
    }

    @Test
    void backupFromNewerSchemaIsRefused() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        BackupService service = service(open(data), data);
        String manifest = "{\"format\":1,\"app\":\"RichPlanner\",\"appVersion\":\"9.0.0\",\"schemaVersion\":99,\"createdAt\":\"2026-01-01T00:00:00Z\"}";
        Path file = temp.resolve("new.zip");
        zip(file, new String[] {"manifest.json", "richplanner.db"}, new String[] {manifest, "x"});
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.inspect(file));
        assertTrue(error.getMessage().contains("nowszej"));
    }

    @Test
    void corruptedDatabaseInBackupIsRefusedAndLeavesNoStaging() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        Database database = open(data);
        BackupService service = service(database, data);
        String manifest = "{\"format\":1,\"app\":\"RichPlanner\",\"appVersion\":\"0.1.0\",\"schemaVersion\":1,\"createdAt\":\"2026-01-01T00:00:00Z\"}";
        Path file = temp.resolve("broken.zip");
        zip(file, new String[] {"manifest.json", "richplanner.db"}, new String[] {manifest, "to nie jest baza sqlite"});
        assertThrows(IllegalArgumentException.class, () -> service.stageRestore(file));
        assertFalse(Files.exists(data.resolve("restore-pending")));
    }

    @Test
    void targetMustBeAZipInAnExistingFolder() throws IOException {
        Path data = Files.createDirectories(temp.resolve("data"));
        BackupService service = service(open(data), data);
        assertThrows(IllegalArgumentException.class, () -> service.create(temp.resolve("kopia.txt")));
        assertThrows(IllegalArgumentException.class, () -> service.create(temp.resolve("brak").resolve("kopia.zip")));
    }

    private static void zip(Path file, String[] names, String[] contents) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < names.length; i++) {
                zip.putNextEntry(new ZipEntry(names[i]));
                zip.write(contents[i].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }
}