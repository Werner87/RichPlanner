package pl.richplanner.infra.xlsx;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Loads report files from a single .xlsx or from a .zip containing .xlsx files (the form XTB exports in).
 * ZIP contents are only read into memory, never extracted to disk, and size limits guard against
 * decompression bombs.
 */
public final class ReportFiles {

    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 200L * 1024 * 1024;
    private static final int MAX_ENTRIES = 50;

    private ReportFiles() {}

    /** One report file: its name, bytes and SHA-256 (used to refuse importing the same file twice). */
    public record ReportFile(String name, byte[] content, String sha256) {}

    public static List<ReportFile> load(Path path) throws IOException {
        String fileName = path.getFileName().toString();
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xlsx")) {
            return List.of(reportFile(fileName, Files.readAllBytes(path)));
        }
        if (lower.endsWith(".zip")) {
            return loadZip(path);
        }
        throw new ReportFormatException("Obsługiwane są pliki .xlsx oraz .zip z raportami: " + fileName);
    }

    private static List<ReportFile> loadZip(Path path) throws IOException {
        List<ReportFile> files = new ArrayList<>();
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(path))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw new ReportFormatException("Archiwum ZIP zawiera zbyt wiele plików.");
                }
                String name = baseName(entry.getName());
                if (entry.isDirectory() || !isReportName(name)) {
                    continue;
                }
                byte[] content = readLimited(zip, MAX_FILE_BYTES);
                total += content.length;
                if (total > MAX_TOTAL_BYTES) {
                    throw new ReportFormatException("Archiwum ZIP jest zbyt duże po rozpakowaniu.");
                }
                files.add(reportFile(name, content));
            }
        }
        if (files.isEmpty()) {
            throw new ReportFormatException("Archiwum ZIP nie zawiera żadnego pliku .xlsx.");
        }
        return files;
    }

    private static boolean isReportName(String name) {
        // "~$" are Excel lock files, "._" are macOS resource forks; neither is a report.
        return name.toLowerCase(Locale.ROOT).endsWith(".xlsx") && !name.startsWith("~$") && !name.startsWith("._");
    }

    /** Last path segment, so that entry names with folders or ".." cannot matter. */
    private static String baseName(String entryName) {
        String normalized = entryName.replace('\\', '/');
        return normalized.substring(normalized.lastIndexOf('/') + 1);
    }

    private static byte[] readLimited(InputStream in, long limit) throws IOException {
        byte[] content = in.readNBytes((int) limit + 1);
        if (content.length > limit) {
            throw new ReportFormatException("Plik w archiwum ZIP jest zbyt duży.");
        }
        return content;
    }

    /** Wraps in-memory content, computing its SHA-256. */
    public static ReportFile of(String name, byte[] content) {
        return reportFile(name, content);
    }

    private static ReportFile reportFile(String name, byte[] content) {
        return new ReportFile(name, content, sha256(content));
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }
}
