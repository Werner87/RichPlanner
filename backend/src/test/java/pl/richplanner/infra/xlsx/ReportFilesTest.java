package pl.richplanner.infra.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportFilesTest {

    @TempDir
    Path dir;

    private Path zip(String name, String... entryNames) throws IOException {
        Path file = dir.resolve(name);
        try (OutputStream out = Files.newOutputStream(file); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String entryName : entryNames) {
                zip.putNextEntry(new ZipEntry(entryName));
                zip.write(entryName.getBytes());
                zip.closeEntry();
            }
        }
        return file;
    }

    @Test
    void readsReportsFromZipAndIgnoresEverythingElse() throws IOException {
        Path file = zip("reports.zip",
                "10000001/PLN_10000001_x.xlsx", "10000001/IKE_10000002_x.xlsx", "10000001/readme.txt",
                "__MACOSX/10000001/._PLN_10000001_x.xlsx", "10000001/~$lock.xlsx");

        List<ReportFiles.ReportFile> files = ReportFiles.load(file);

        assertEquals(List.of("PLN_10000001_x.xlsx", "IKE_10000002_x.xlsx"),
                files.stream().map(ReportFiles.ReportFile::name).toList());
        assertEquals(64, files.get(0).sha256().length());
    }

    @Test
    void sameContentGivesSameHashAndDifferentContentDoesNot() throws IOException {
        Path a = dir.resolve("a.xlsx");
        Path b = dir.resolve("b.xlsx");
        Path c = dir.resolve("c.xlsx");
        Files.writeString(a, "same");
        Files.writeString(b, "same");
        Files.writeString(c, "other");

        assertEquals(ReportFiles.load(a).get(0).sha256(), ReportFiles.load(b).get(0).sha256());
        org.junit.jupiter.api.Assertions.assertNotEquals(
                ReportFiles.load(a).get(0).sha256(), ReportFiles.load(c).get(0).sha256());
    }

    @Test
    void rejectsUnsupportedExtensionAndZipWithoutReports() throws IOException {
        Path txt = dir.resolve("notes.txt");
        Files.writeString(txt, "x");
        Path emptyZip = zip("empty.zip", "readme.txt");

        assertThrows(ReportFormatException.class, () -> ReportFiles.load(txt));
        assertThrows(ReportFormatException.class, () -> ReportFiles.load(emptyZip));
    }
}
