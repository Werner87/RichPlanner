package pl.richplanner.infra.xlsx;

/** A single cell cannot be read as the expected type. The parser turns it into a row-level issue. */
class CellFormatException extends RuntimeException {

    CellFormatException(String message) {
        super(message);
    }
}
