package pl.richplanner.api;

import pl.richplanner.app.SimulationRequest;
import pl.richplanner.app.SimulationService;

/** Forecasts. A run is a pure calculation: nothing is stored and the real portfolio is not touched. */
final class SimulationRoutes {

    private final SimulationService service;

    SimulationRoutes(SimulationService service) {
        this.service = service;
    }

    void register(Router router) {
        router.add("POST", "/api/simulations/run", request -> ApiResponse.json(service.run(request.body(SimulationRequest.class))));
    }
}