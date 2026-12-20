package pl.richplanner.api;

import pl.richplanner.app.FiRequest;
import pl.richplanner.app.FiService;

/** Financial-independence forecast. A pure calculation: nothing is stored and the real portfolio is not touched. */
final class FiRoutes {

    private final FiService service;

    FiRoutes(FiService service) {
        this.service = service;
    }

    void register(Router router) {
        router.add("POST", "/api/fi/run", request -> ApiResponse.json(service.run(request.body(FiRequest.class))));
    }
}
