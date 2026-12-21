package pl.richplanner.api;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import pl.richplanner.app.DataResetService;

/** Clearing of application data. Always an explicit request with named scopes; nothing is cleared by default. */
final class DataResetRoutes {

    private final DataResetService service;

    DataResetRoutes(DataResetService service) {
        this.service = service;
    }

    record ClearBody(List<String> scopes, Boolean keepSafetyCopy) {}

    record RemoveAccountBody(Boolean keepSafetyCopy) {}

    void register(Router router) {
        router.add("DELETE", "/api/accounts/{id}", request -> {
            // the body is optional: without it a safety copy is written first
            RemoveAccountBody body = request.body().length == 0 ? new RemoveAccountBody(null) : request.body(RemoveAccountBody.class);
            boolean keep = body.keepSafetyCopy() == null || body.keepSafetyCopy();
            return ApiResponse.json(service.deleteAccount(request.id("id"), keep));
        });
        router.add("POST", "/api/data/clear", request -> {
            ClearBody body = request.body(ClearBody.class);
            if (body.scopes() == null || body.scopes().isEmpty()) {
                throw new ApiException(400, "Nie wskazano, co wyczyścić.");
            }
            Set<DataResetService.Scope> scopes = EnumSet.noneOf(DataResetService.Scope.class);
            for (String name : body.scopes()) {
                try {
                    scopes.add(DataResetService.Scope.valueOf(name));
                } catch (IllegalArgumentException | NullPointerException e) {
                    throw new ApiException(400, "Nieznany zakres czyszczenia: " + name);
                }
            }
            boolean keep = body.keepSafetyCopy() == null || body.keepSafetyCopy();
            return ApiResponse.json(service.clear(scopes, keep));
        });
    }
}
