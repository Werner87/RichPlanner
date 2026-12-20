package pl.richplanner.app;

/** The import was refused for a business reason (duplicate file, blocking errors, conflicting data). */
public class ImportRejectedException extends RuntimeException {

    public ImportRejectedException(String message) {
        super(message);
    }
}
