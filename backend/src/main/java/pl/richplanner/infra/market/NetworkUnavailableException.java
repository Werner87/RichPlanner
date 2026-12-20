package pl.richplanner.infra.market;

/** The internet could not be reached. The message is meant to be shown to the user. */
public final class NetworkUnavailableException extends RuntimeException {

    public NetworkUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}