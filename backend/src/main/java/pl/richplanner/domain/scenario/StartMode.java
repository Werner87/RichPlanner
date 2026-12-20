package pl.richplanner.domain.scenario;

/** Where a scenario's starting capital comes from. */
public enum StartMode {
    /** Taken from the real portfolio as of an import. */
    PORTFOLIO,
    /** Typed in by the user. */
    MANUAL
}
