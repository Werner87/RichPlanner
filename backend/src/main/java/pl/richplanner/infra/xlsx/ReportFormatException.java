package pl.richplanner.infra.xlsx;

/** The file is not a readable XLSX/ZIP report at all (as opposed to row-level problems, which are issues). */
public class ReportFormatException extends RuntimeException {

    public ReportFormatException(String message) {
        super(message);
    }

    public ReportFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
