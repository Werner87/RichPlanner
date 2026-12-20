package pl.richplanner.domain.scenario;

import java.time.Instant;
import java.time.LocalDate;

/**
 * An independent what-if scenario. {@code paramsJson} holds the simulation parameters; it is kept
 * opaque here so that scenarios stay loadable as the parameter set grows.
 *
 * @param startBatchId import whose portfolio state is the starting point (null for MANUAL)
 */
public record Scenario(
        long id,
        String name,
        String description,
        StartMode startMode,
        LocalDate startDate,
        Long startBatchId,
        String paramsJson,
        Instant createdAt,
        Instant updatedAt) {}
