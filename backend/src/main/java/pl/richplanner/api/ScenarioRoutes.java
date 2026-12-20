package pl.richplanner.api;

import com.fasterxml.jackson.databind.JsonNode;
import pl.richplanner.app.ScenarioService;

/** Saved scenarios. They hold assumptions only and never change real portfolio data. */
final class ScenarioRoutes {

    private final ScenarioService service;

    ScenarioRoutes(ScenarioService service) {
        this.service = service;
    }

    record SaveBody(String name, String description, JsonNode request, JsonNode form) {}

    record CopyBody(String name) {}

    void register(Router router) {
        router.add("GET", "/api/scenarios", request -> ApiResponse.json(service.list()));
        router.add("POST", "/api/scenarios", request -> {
            SaveBody body = request.body(SaveBody.class);
            return ApiResponse.json(201, service.create(body.name(), body.description(), body.request(), body.form()));
        });
        router.add("PUT", "/api/scenarios/{id}", request -> {
            SaveBody body = request.body(SaveBody.class);
            return ApiResponse.json(
                    service.update(request.id("id"), body.name(), body.description(), body.request(), body.form()));
        });
        router.add("POST", "/api/scenarios/{id}/copy", request ->
                ApiResponse.json(201, service.copy(request.id("id"), request.body(CopyBody.class).name())));
        router.add("POST", "/api/scenarios/{id}/run", request -> ApiResponse.json(service.run(request.id("id"))));
        router.add("DELETE", "/api/scenarios/{id}", request -> {
            service.delete(request.id("id"));
            return ApiResponse.noContent();
        });
    }
}