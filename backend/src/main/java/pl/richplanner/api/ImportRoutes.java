package pl.richplanner.api;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import pl.richplanner.app.FilePreview;
import pl.richplanner.app.ImportHistoryEntry;
import pl.richplanner.app.ImportOptions;
import pl.richplanner.app.ImportResult;
import pl.richplanner.app.ImportService;
import pl.richplanner.app.InstrumentChoice;
import pl.richplanner.domain.portfolio.AccountType;
import pl.richplanner.domain.report.ReportIssue;

/**
 * Import endpoints: preview a file, commit a previewed file, list the history. A preview stays on the
 * server; the commit only names it, so what gets stored is exactly what the user saw.
 */
final class ImportRoutes {

    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final int MAX_NAME_LENGTH = 60;

    private final ImportService service;
    private final PreviewStore previews = new PreviewStore();

    ImportRoutes(ImportService service) {
        this.service = service;
    }

    void register(Router router) {
        router.add("POST", "/api/imports/preview", this::preview);
        router.add("POST", "/api/imports/commit", this::commit);
        router.add("GET", "/api/imports", this::history);
    }

    record PathBody(String path) {}

    record PreviewDto(
            String previewId,
            String fileName,
            String reportLabel,
            String accountNumber,
            Instant dateFrom,
            Instant dateTo,
            boolean canImport,
            boolean alreadyImported,
            boolean accountKnown,
            int newOperations,
            int duplicateOperations,
            int closedPositions,
            int openPositions,
            BigDecimal cashTotal,
            String accountType,
            String accountName,
            List<InstrumentChoice> instruments,
            List<ReportIssue> issues) {}

    record CommitBody(
            String previewId, String accountType, String accountName, Map<String, String> instrumentCurrencies) {}

    record HistoryDto(
            long id,
            String accountName,
            String fileName,
            String reportType,
            Instant asOf,
            Instant importedAt,
            String status,
            String message) {}

    private ApiResponse preview(ApiRequest request) throws IOException {
        PathBody body = request.body(PathBody.class);
        Path path = existingFile(body.path());
        List<PreviewDto> result = new ArrayList<>();
        for (FilePreview preview : service.preview(path)) {
            result.add(toDto(previews.put(preview), preview));
        }
        return ApiResponse.json(result);
    }

    private ApiResponse commit(ApiRequest request) {
        CommitBody body = request.body(CommitBody.class);
        FilePreview preview = body.previewId() == null ? null : previews.get(body.previewId());
        if (preview == null) {
            throw ApiException.notFound("Podgląd wygasł. Wczytaj plik raportu ponownie.");
        }
        ImportResult result = service.commit(preview, options(body, preview));
        previews.remove(body.previewId());
        return ApiResponse.json(result);
    }

    private ApiResponse history(ApiRequest request) {
        List<HistoryDto> entries = new ArrayList<>();
        for (ImportHistoryEntry entry : service.history()) {
            var batch = entry.batch();
            entries.add(new HistoryDto(batch.id(), entry.accountName(), batch.fileName(), batch.reportType(),
                    batch.asOf(), batch.importedAt(), batch.status().name(), batch.message()));
        }
        return ApiResponse.json(entries);
    }

    private static ImportOptions options(CommitBody body, FilePreview preview) {
        ImportOptions defaults = ImportOptions.defaultsFor(preview);
        AccountType type = defaults.accountType();
        if (body.accountType() != null && !body.accountType().isBlank()) {
            try {
                type = AccountType.valueOf(body.accountType().strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Nieznany typ konta: " + body.accountType());
            }
        }
        String name = defaults.accountName();
        if (body.accountName() != null && !body.accountName().isBlank()) {
            name = body.accountName().strip();
            if (name.length() > MAX_NAME_LENGTH) {
                throw ApiException.badRequest("Nazwa konta może mieć najwyżej " + MAX_NAME_LENGTH + " znaków.");
            }
        }
        Map<String, String> currencies = new java.util.HashMap<>();
        if (body.instrumentCurrencies() != null) {
            body.instrumentCurrencies().forEach((ticker, currency) -> {
                String normalized = currency == null ? "" : currency.strip().toUpperCase(Locale.ROOT);
                if (!CURRENCY.matcher(normalized).matches()) {
                    throw ApiException.badRequest("Waluta musi mieć 3 litery, np. USD: " + currency);
                }
                currencies.put(ticker, normalized);
            });
        }
        return new ImportOptions(type, name, currencies);
    }

    private PreviewDto toDto(String previewId, FilePreview preview) {
        var report = preview.report();
        ImportOptions defaults = ImportOptions.defaultsFor(preview);
        return new PreviewDto(previewId, preview.fileName(), preview.reportLabel(), report.accountNumber(),
                report.dateFrom(), report.dateTo(), preview.canImport(), preview.alreadyImported(),
                preview.accountKnown(), preview.newOperations(), preview.duplicateOperations(),
                report.closedPositions().size(), report.openPositions().positions().size(), report.cashTotal(),
                defaults.accountType().name(), defaults.accountName(), service.instrumentChoices(preview),
                preview.issues());
    }

    private static Path existingFile(String text) {
        if (text == null || text.isBlank()) {
            throw ApiException.badRequest("Podaj ścieżkę do pliku raportu.");
        }
        Path path;
        try {
            path = Path.of(text.strip());
        } catch (InvalidPathException e) {
            throw ApiException.badRequest("Nieprawidłowa ścieżka pliku.");
        }
        if (!Files.isRegularFile(path)) {
            throw ApiException.badRequest("Nie znaleziono pliku: " + path.getFileName());
        }
        return path;
    }
}
