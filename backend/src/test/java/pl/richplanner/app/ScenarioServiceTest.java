package pl.richplanner.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pl.richplanner.infra.db.Database;

class ScenarioServiceTest {

    @TempDir
    Path dir;

    private final ObjectMapper json = new ObjectMapper();
    private ScenarioService service;
    private Database db;

    @BeforeEach
    void setUp() {
        db = Database.open(dir.resolve("t.db"));
        Clock clock = Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);
        service = new ScenarioService(db, new SimulationService(new PortfolioService(db), clock), clock, json);
    }

    private JsonNode request(String capital, String contribution, String annualReturn) throws Exception {
        return json.readTree("""
                {"startMode":"MANUAL","initialCapital":"%s","monthlyContribution":"%s",
                 "annualReturn":"%s","annualInflation":"0.03","horizonMonths":24}
                """.formatted(capital, contribution, annualReturn));
    }

    @Test
    void savesListsAndRunsAScenarioWithoutTouchingRealData() throws Exception {
        var form = json.readTree("{\"years\":\"2\"}");

        var saved = service.create("  Spokojny plan ", "opis", request("1000", "100", "0.05"), form);

        assertEquals("Spokojny plan", saved.name());
        assertEquals("MANUAL", saved.startMode());
        assertEquals("2026-12-20", saved.startDate());
        assertEquals("2", saved.form().get("years").asText());
        assertEquals(1, service.list().size());
        var response = service.run(saved.id());
        assertEquals(25, response.scenarios().get(0).points().size());
        assertTrue(new PortfolioService(db).overview().accounts().isEmpty());
    }

    @Test
    void refusesScenariosThatCannotBeCalculatedAndBadNames() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> service.create("Zły", "", request("-5", "0", "0.05"), null));
        assertThrows(IllegalArgumentException.class, () -> service.create("   ", "", request("1", "0", "0.05"), null));
        assertThrows(IllegalArgumentException.class, () -> service.create("x".repeat(81), "", request("1", "0", "0.05"), null));
        assertThrows(IllegalArgumentException.class, () -> service.create("Pusty", "", null, null));
        assertTrue(service.list().isEmpty());
    }

    @Test
    void updatesRenamesCopiesIndependentlyAndDeletes() throws Exception {
        var original = service.create("Plan A", "", request("1000", "100", "0.05"), null);

        var renamed = service.update(original.id(), "Plan A2", "nowy opis", null, null);
        assertEquals("Plan A2", renamed.name());
        assertEquals("nowy opis", renamed.description());
        assertEquals("0.05", renamed.request().get("annualReturn").asText());

        var changed = service.update(original.id(), "Plan A2", "", request("2000", "0", "0.07"), null);
        assertEquals("0.07", changed.request().get("annualReturn").asText());

        var copy = service.copy(original.id(), "Plan B");
        assertNotEquals(original.id(), copy.id());
        service.update(copy.id(), "Plan B", "", request("1", "0", "0.01"), null);
        assertEquals("0.07", service.list().stream().filter(s -> s.id() == original.id()).findFirst().get()
                .request().get("annualReturn").asText());

        service.delete(original.id());
        assertEquals(1, service.list().size());
        assertThrows(NoSuchElementException.class, () -> service.run(original.id()));
        assertThrows(NoSuchElementException.class, () -> service.delete(original.id()));
    }
}