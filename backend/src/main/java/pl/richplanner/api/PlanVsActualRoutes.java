package pl.richplanner.api;

import pl.richplanner.app.PlanVsActualRequest;
import pl.richplanner.app.PlanVsActualService;

/** Plan versus real valuations. Read only: nothing is stored or changed. */
final class PlanVsActualRoutes {

    private final PlanVsActualService service;

    PlanVsActualRoutes(PlanVsActualService service) {
        this.service = service;
    }

    void register(Router router) {
        router.add("POST", "/api/plan-vs-actual/run", request -> ApiResponse.json(service.run(request.body(PlanVsActualRequest.class))));
    }
}