package pl.richplanner.api;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import pl.richplanner.app.ExpenseService;

/** Everyday spending loaded from CSV receipts. Reading a file stores nothing; the import is a separate call. */
final class ExpenseRoutes {

    private final ExpenseService service;

    ExpenseRoutes(ExpenseService service) {
        this.service = service;
    }

    record PathBody(String path) {}

    record ImportBody(String path, String date, String store, String category, boolean confirmDuplicate) {}

    record MonthBody(String month) {}

    record AverageBody(String period, Integer months) {}

    void register(Router router) {
        router.add("POST", "/api/expenses/preview",
                request -> ApiResponse.json(service.preview(file(request.body(PathBody.class).path()))));
        router.add("POST", "/api/expenses/import", request -> {
            ImportBody body = request.body(ImportBody.class);
            ExpenseService.Stored stored = service.importFile(
                    file(body.path()), new ExpenseService.ImportRequest(body.date(), body.store(), body.category(), body.confirmDuplicate()));
            return ApiResponse.json(201, stored);
        });
        router.add("GET", "/api/expenses/months", request -> ApiResponse.json(service.months()));
        router.add("POST", "/api/expenses/month",
                request -> ApiResponse.json(service.month(request.body(MonthBody.class).month())));
        router.add("POST", "/api/expenses/average", request -> {
            AverageBody body = request.body(AverageBody.class);
            String name = body.period();
            ExpenseService.Period period;
            try {
                period = ExpenseService.Period.valueOf(name == null ? "" : name.strip());
            } catch (IllegalArgumentException e) {
                throw new ApiException(400, "Nieznany okres. Dozwolone: THIS_MONTH, LAST_2, LAST_3, LAST_6, LAST_12, ALL, CUSTOM.");
            }
            return ApiResponse.json(service.average(period, body.months()));
        });
        router.add("DELETE", "/api/expenses/months/{month}", request -> {
            service.deleteMonth(request.pathParams().get("month"));
            return ApiResponse.noContent();
        });
        router.add("DELETE", "/api/expenses/purchases/{id}", request -> {
            service.delete(request.id("id"));
            return ApiResponse.noContent();
        });
    }

    private static Path file(String path) {
        if (path == null || path.isBlank()) {
            throw new ApiException(400, "Nie wskazano pliku.");
        }
        Path file;
        try {
            file = Path.of(path);
        } catch (InvalidPathException e) {
            throw new ApiException(400, "Nieprawidłowa ścieżka pliku.");
        }
        if (!Files.isRegularFile(file)) {
            throw new ApiException(400, "Nie znaleziono pliku.");
        }
        return file;
    }
}
