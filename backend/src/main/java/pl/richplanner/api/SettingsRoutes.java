package pl.richplanner.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.Map;
import java.util.Set;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.repo.SettingsRepository;

/**
 * Stores UI preferences (such as the dashboard layout) in the local database, so they travel with a
 * backup. Only known keys are accepted, and each value must be valid JSON of limited size.
 */
final class SettingsRoutes {

    private static final Set<String> KEYS = Set.of(
            "dashboard.layout", "simulator.form", "scenarios.cash", "fi.form", "plan.form", "budget.data");
    private static final int MAX_VALUE_LENGTH = 20_000;

    private final Database database;
    private final SettingsRepository settings = new SettingsRepository();

    SettingsRoutes(Database database) {
        this.database = database;
    }

    void register(Router router) {
        router.add("GET", "/api/settings/{key}", this::get);
        router.add("PUT", "/api/settings/{key}", this::put);
    }

    record ValueBody(String value) {}

    private ApiResponse get(ApiRequest request) {
        String key = knownKey(request);
        String value = database.withConnection(connection -> settings.get(connection, key)).orElse(null);
        return ApiResponse.json(new ValueBody(value));
    }

    private ApiResponse put(ApiRequest request) {
        String key = knownKey(request);
        String value = request.body(ValueBody.class).value();
        if (value == null || value.length() > MAX_VALUE_LENGTH) {
            throw ApiException.badRequest("Nieprawidłowa wartość ustawienia.");
        }
        try {
            Json.MAPPER.readTree(value);
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Ustawienie musi być poprawnym JSON-em.");
        }
        database.runInTransaction(connection -> settings.put(connection, key, value));
        return ApiResponse.json(Map.of("saved", true));
    }

    private static String knownKey(ApiRequest request) {
        String key = request.pathParams().get("key");
        if (!KEYS.contains(key)) {
            throw ApiException.notFound("Nieznane ustawienie.");
        }
        return key;
    }
}
