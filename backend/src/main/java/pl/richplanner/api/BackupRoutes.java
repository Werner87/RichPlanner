package pl.richplanner.api;

import java.nio.file.Files;
import java.nio.file.Path;
import pl.richplanner.app.BackupService;

/** Backup and restore. A restore only stages the data; the app restarts the backend to apply it. */
final class BackupRoutes {

    private final BackupService service;

    BackupRoutes(BackupService service) {
        this.service = service;
    }

    record PathBody(String path) {}

    record RestoreResult(BackupService.Info backup, boolean restartRequired) {}

    private static Path existingFile(PathBody body) {
        if (body.path() == null || body.path().isBlank()) {
            throw new ApiException(400, "Nie wskazano pliku.");
        }
        Path file = Path.of(body.path());
        if (!Files.isRegularFile(file)) {
            throw new ApiException(400, "Nie znaleziono pliku.");
        }
        return file;
    }

    record SafetyBody(String reason) {}

    record SafetyResult(String path) {}

    void register(Router router) {
        // A copy the app asks for itself before something risky, kept in backups-auto. Only known reasons.
        router.add("POST", "/api/backup/safety", request -> {
            SafetyBody body = request.body(SafetyBody.class);
            if (body.reason() == null || !body.reason().equals("update")) {
                throw new ApiException(400, "Nieznany powód kopii awaryjnej.");
            }
            return ApiResponse.json(201, new SafetyResult(service.createSafetyCopy("before-update-").toString()));
        });
        router.add("POST", "/api/backup/create", request -> {
            PathBody body = request.body(PathBody.class);
            if (body.path() == null || body.path().isBlank()) {
                throw new ApiException(400, "Nie wskazano miejsca zapisu.");
            }
            return ApiResponse.json(201, service.create(Path.of(body.path())));
        });
        router.add("POST", "/api/backup/inspect", request -> ApiResponse.json(service.inspect(existingFile(request.body(PathBody.class)))));
        router.add("POST", "/api/backup/restore", request ->
                ApiResponse.json(new RestoreResult(service.stageRestore(existingFile(request.body(PathBody.class))), true)));
    }
}