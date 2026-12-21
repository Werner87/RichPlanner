package pl.richplanner.api;

import pl.richplanner.app.BudgetService;

/** Budget figures from lines typed by the user. A pure calculation: nothing is stored and no real data is read. */
final class BudgetRoutes {

    private final BudgetService service;

    BudgetRoutes(BudgetService service) {
        this.service = service;
    }

    void register(Router router) {
        router.add("POST", "/api/budget/summary",
                request -> ApiResponse.json(service.summarize(request.body(BudgetService.BudgetRequest.class))));
    }
}