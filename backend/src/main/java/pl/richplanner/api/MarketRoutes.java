package pl.richplanner.api;

import java.nio.file.Files;
import java.nio.file.Path;
import pl.richplanner.app.MarketDataService;
import pl.richplanner.app.MarketDataService.BacktestRequest;
import pl.richplanner.app.MarketDataService.DownloadRequest;
import pl.richplanner.app.MarketDataService.FxRequest;

/** Historical prices. Downloads happen only on an explicit request here; nothing else uses the network. */
final class MarketRoutes {

    private final MarketDataService service;

    MarketRoutes(MarketDataService service) {
        this.service = service;
    }

    record CsvBody(Long instrumentId, String currency, String path) {}

    void register(Router router) {
        router.add("GET", "/api/market", request -> ApiResponse.json(service.overview()));
        router.add("POST", "/api/market/download", request -> ApiResponse.json(201, service.downloadPrices(request.body(DownloadRequest.class))));
        router.add("POST", "/api/market/search", request -> ApiResponse.json(service.searchSymbols(request.body(MarketDataService.SearchRequest.class))));
        router.add("POST", "/api/market/fx/download", request -> ApiResponse.json(201, service.downloadFx(request.body(FxRequest.class))));
        router.add("POST", "/api/market/csv", request -> {
            CsvBody body = request.body(CsvBody.class);
            if (body.path() == null || body.path().isBlank()) {
                throw new ApiException(400, "Nie wskazano pliku.");
            }
            Path file = Path.of(body.path());
            if (!Files.isRegularFile(file)) {
                throw new ApiException(400, "Nie znaleziono pliku.");
            }
            return ApiResponse.json(201, service.importCsv(new MarketDataService.CsvRequest(body.instrumentId(), body.currency(), file)));
        });
        router.add("DELETE", "/api/market/series/{id}", request -> {
            service.deleteSeries(request.id("id"));
            return ApiResponse.noContent();
        });
        router.add("POST", "/api/market/backtest", request -> ApiResponse.json(service.backtest(request.body(BacktestRequest.class))));
        router.add("GET", "/api/market/stats/{id}", request -> ApiResponse.json(service.stats(request.id("id"))));
    }
}