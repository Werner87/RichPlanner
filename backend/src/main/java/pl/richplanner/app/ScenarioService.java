package pl.richplanner.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import pl.richplanner.domain.scenario.Scenario;
import pl.richplanner.infra.db.Database;
import pl.richplanner.infra.repo.ScenarioRepository;

/**
 * Saved what-if scenarios. A scenario stores the assumptions of a simulation (never results and never
 * real data), so it can be opened, changed, copied and compared freely. Before anything is saved the
 * assumptions are run once, so a scenario that cannot be calculated is refused with a readable message.
 *
 * <p>Stored text is {@code {"request": ..., "form": ...}}: the request is what the calculation needs,
 * the form is what the user typed, kept opaque so the screen can reopen it exactly as it was.
 */
public final class ScenarioService {

    private static final int MAX_NAME = 80;
    private static final int MAX_DESCRIPTION = 500;
    private static final int MAX_FORM_LENGTH = 20_000;

    private final Database database;
    private final SimulationService simulations;
    private final Clock clock;
    private final ObjectMapper json;
    private final ScenarioRepository repository = new ScenarioRepository();

    public ScenarioService(Database database, SimulationService simulations, Clock clock, ObjectMapper json) {
        this.json = json;
        this.database = database;
        this.simulations = simulations;
        this.clock = clock;
    }

    /** A scenario as shown to the user, with its parsed assumptions. */
    public record ScenarioView(
            long id,
            String name,
            String description,
            String startMode,
            String startDate,
            Instant createdAt,
            Instant updatedAt,
            JsonNode request,
            JsonNode form) {}

    public List<ScenarioView> list() {
        return database.withConnection(repository::findAll).stream().map(this::view).toList();
    }

    public ScenarioView create(String name, String description, JsonNode request, JsonNode form) {
        String cleanName = name(name);
        String cleanDescription = description(description);
        SimulationResponse response = check(request);
        String params = params(request, form);
        Instant now = clock.instant();
        Scenario saved = database.inTransaction(connection -> repository.create(connection, cleanName, cleanDescription,
                response.start().mode(), response.start().startDate(), null, params, now));
        return view(saved);
    }

    /** Changes name and description, and the assumptions when a request is given. */
    public ScenarioView update(long id, String name, String description, JsonNode request, JsonNode form) {
        String cleanName = name(name);
        String cleanDescription = description(description);
        Scenario current = find(id);
        Scenario changed = current;
        if (request != null) {
            SimulationResponse response = check(request);
            changed = new Scenario(id, cleanName, cleanDescription, response.start().mode(), response.start().startDate(),
                    null, params(request, form), current.createdAt(), current.updatedAt());
        } else {
            changed = new Scenario(id, cleanName, cleanDescription, current.startMode(), current.startDate(),
                    current.startBatchId(), current.paramsJson(), current.createdAt(), current.updatedAt());
        }
        Scenario toSave = changed;
        Instant now = clock.instant();
        return view(database.inTransaction(connection -> repository.update(connection, toSave, now)));
    }

    public ScenarioView copy(long id, String name) {
        String cleanName = name(name);
        find(id);
        Instant now = clock.instant();
        return view(database.inTransaction(connection -> repository.copy(connection, id, cleanName, now)));
    }

    public void delete(long id) {
        find(id);
        database.runInTransaction(connection -> repository.delete(connection, id));
    }

    /** Runs the stored assumptions again, against the portfolio as it is now when they start from it. */
    public SimulationResponse run(long id) {
        return simulations.run(read(find(id).paramsJson(), "request", SimulationRequest.class));
    }

    private Scenario find(long id) {
        return database.withConnection(connection -> repository.findById(connection, id))
                .orElseThrow(() -> new NoSuchElementException("Nie znaleziono scenariusza."));
    }

    private SimulationResponse check(JsonNode request) {
        if (request == null || request.isNull()) {
            throw new IllegalArgumentException("Brak założeń scenariusza.");
        }
        return simulations.run(json.convertValue(request, SimulationRequest.class));
    }

    private String params(JsonNode request, JsonNode form) {
        ObjectNode node = json.createObjectNode();
        node.set("request", request);
        node.set("form", form == null ? json.nullNode() : form);
        String text = node.toString();
        if (form != null && form.toString().length() > MAX_FORM_LENGTH) {
            throw new IllegalArgumentException("Ustawienia scenariusza są zbyt duże.");
        }
        return text;
    }

    private <T> T read(String paramsJson, String field, Class<T> type) {
        try {
            return json.treeToValue(json.readTree(paramsJson).get(field), type);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Zapisany scenariusz jest uszkodzony.", e);
        }
    }

    private ScenarioView view(Scenario scenario) {
        JsonNode params;
        try {
            params = json.readTree(scenario.paramsJson());
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Zapisany scenariusz jest uszkodzony.", e);
        }
        return new ScenarioView(scenario.id(), scenario.name(), scenario.description(), scenario.startMode().name(),
                scenario.startDate().toString(), scenario.createdAt(), scenario.updatedAt(), params.get("request"),
                params.get("form"));
    }

    private static String name(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Podaj nazwę scenariusza.");
        }
        if (name.length() > MAX_NAME) {
            throw new IllegalArgumentException("Nazwa scenariusza może mieć najwyżej " + MAX_NAME + " znaków.");
        }
        return name;
    }

    private static String description(String value) {
        String text = value == null ? "" : value.strip();
        if (text.length() > MAX_DESCRIPTION) {
            throw new IllegalArgumentException("Opis może mieć najwyżej " + MAX_DESCRIPTION + " znaków.");
        }
        return text;
    }
}