package pl.richplanner.domain.report;

/** Normalises product names, which XTB spells inconsistently between sheets. */
public final class ProductNames {

    private ProductNames() {}

    /** The Open Positions sheet says "Investment Plan" where the other sheets say "Investment Plans". */
    public static String normalize(String name) {
        String trimmed = name.strip();
        return "Investment Plan".equalsIgnoreCase(trimmed) ? "Investment Plans" : trimmed;
    }
}
