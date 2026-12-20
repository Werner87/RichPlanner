package pl.richplanner.infra.market;

/** The data source does not know the symbol. Lets callers try another spelling of it. */
public final class SymbolNotFoundException extends IllegalArgumentException {

    public SymbolNotFoundException(String message) {
        super(message);
    }
}