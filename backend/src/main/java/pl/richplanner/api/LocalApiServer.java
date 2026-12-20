package pl.richplanner.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.Executors;
import pl.richplanner.app.ImportService;
import pl.richplanner.app.InstrumentCatalogService;
import pl.richplanner.app.PortfolioService;
import pl.richplanner.app.ScenarioService;
import pl.richplanner.app.SimulationService;
import pl.richplanner.app.ImportRejectedException;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.db.Migrator;
import pl.richplanner.infra.xlsx.ReportFormatException;
import pl.richplanner.infra.xlsx.XtbReportParser;

/**
 * Loopback-only HTTP API used by the desktop UI. Every request (except CORS preflight) must carry
 * the session token in the {@value #TOKEN_HEADER} header. Nothing is reachable from the network.
 */
public final class LocalApiServer {

    public static final String TOKEN_HEADER = "X-RichPlanner-Token";
    public static final String VERSION = "0.2.1";

    private static final int MAX_BODY_BYTES = 1024 * 1024;

    private final HttpServer server;
    private final byte[] tokenBytes;
    private final Database database;
    private final Router router = new Router();

    private LocalApiServer(HttpServer server, String token, Database database) {
        this.server = server;
        this.tokenBytes = token.getBytes(StandardCharsets.UTF_8);
        this.database = database;
    }

    /**
     * Starts the server on a random free loopback port.
     *
     * @param dataDir the application data folder, where instrument pictures are kept
     */
    public static LocalApiServer start(String token, Database database, Path dataDir) throws IOException {
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        LocalApiServer api = new LocalApiServer(http, token, database);
        api.registerRoutes(dataDir);
        http.createContext("/api/", api::handle);
        http.setExecutor(Executors.newFixedThreadPool(4));
        http.start();
        return api;
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
    }

    private void registerRoutes(Path dataDir) {
        router.add("GET", "/api/health", this::health);
        new ImportRoutes(new ImportService(database, new XtbReportParser(), Clock.systemUTC())).register(router);
        PortfolioService portfolioService = new PortfolioService(database);
        new PortfolioRoutes(portfolioService, new InstrumentCatalogService(database, dataDir)).register(router);
        new SettingsRoutes(database).register(router);
        SimulationService simulationService = new SimulationService(portfolioService, Clock.systemUTC());
        new SimulationRoutes(simulationService).register(router);
        new FiRoutes(new pl.richplanner.app.FiService(portfolioService, Clock.systemUTC())).register(router);
        new PlanVsActualRoutes(new pl.richplanner.app.PlanVsActualService(portfolioService)).register(router);
        new BudgetRoutes(new pl.richplanner.app.BudgetService()).register(router);
        pl.richplanner.app.BackupService backupService = new pl.richplanner.app.BackupService(database, dataDir, VERSION, Clock.systemUTC());
        new BackupRoutes(backupService).register(router);
        new DataResetRoutes(new pl.richplanner.app.DataResetService(database, backupService, dataDir, Clock.systemUTC())).register(router);
        new MarketRoutes(new pl.richplanner.app.MarketDataService(database, new pl.richplanner.infra.market.NetworkGate(Clock.systemUTC()),
                pl.richplanner.infra.market.YahooClient.production(), Clock.systemUTC())).register(router);
        new ScenarioRoutes(new ScenarioService(database, simulationService, Clock.systemUTC(), Json.MAPPER)).register(router);
    }

    private ApiResponse health(ApiRequest request) {
        int schemaVersion = database.withConnection(Migrator::currentVersion);
        return ApiResponse.json(Map.of(
                "status", "ok",
                "version", VERSION,
                "javaVersion", System.getProperty("java.version"),
                "schemaVersion", schemaVersion));
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            addCorsHeaders(ex);
            if ("OPTIONS".equals(ex.getRequestMethod())) {
                ex.sendResponseHeaders(204, -1);
                return;
            }
            if (!isAuthorized(ex)) {
                send(ex, ApiResponse.error(401, "Brak autoryzacji."));
                return;
            }
            send(ex, dispatch(ex));
        }
    }

    private ApiResponse dispatch(HttpExchange ex) {
        try {
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getPath();
            Router.Match match = router.find(method, path);
            if (match.handler() == null) {
                return match.pathKnown()
                        ? ApiResponse.error(405, "Metoda niedozwolona.")
                        : ApiResponse.error(404, "Nie znaleziono.");
            }
            byte[] body = readBody(ex.getRequestBody());
            return match.handler().handle(new ApiRequest(method, path, match.params(), body));
        } catch (ApiException e) {
            return ApiResponse.error(e.status(), e.getMessage());
        } catch (ImportRejectedException e) {
            return ApiResponse.error(409, e.getMessage());
        } catch (ReportFormatException | IllegalArgumentException e) {
            return ApiResponse.error(400, e.getMessage());
        } catch (java.util.NoSuchElementException e) {
            return ApiResponse.error(404, e.getMessage());
        } catch (IOException e) {
            return ApiResponse.error(400, "Nie udało się odczytać pliku.");
        } catch (Exception e) {
            // Details stay in the log; the UI gets a generic message so internals are not exposed.
            e.printStackTrace();
            return ApiResponse.error(500, "Wystąpił nieoczekiwany błąd.");
        }
    }

    private static byte[] readBody(InputStream in) throws IOException {
        byte[] data = in.readNBytes(MAX_BODY_BYTES + 1);
        if (data.length > MAX_BODY_BYTES) {
            throw ApiException.badRequest("Żądanie jest zbyt duże.");
        }
        return data;
    }

    private boolean isAuthorized(HttpExchange ex) {
        String provided = ex.getRequestHeaders().getFirst(TOKEN_HEADER);
        if (provided == null) {
            return false;
        }
        return MessageDigest.isEqual(tokenBytes, provided.getBytes(StandardCharsets.UTF_8));
    }

    private static void addCorsHeaders(HttpExchange ex) {
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", TOKEN_HEADER + ", Content-Type");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
    }

    private static void send(HttpExchange ex, ApiResponse response) throws IOException {
        ex.getResponseHeaders().set("Content-Type", response.contentType());
        if (response.status() == 204) {
            ex.sendResponseHeaders(204, -1);
            return;
        }
        ex.sendResponseHeaders(response.status(), response.body().length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(response.body());
        }
    }
}
