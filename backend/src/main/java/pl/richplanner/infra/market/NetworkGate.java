package pl.richplanner.infra.market;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The only way the application reaches the internet. The gate is closed by default and opens for the
 * duration of one explicit operation (a download the user asked for), then closes again. Only one
 * operation can hold it at a time. The rest of the application contains no network code.
 */
public final class NetworkGate {

    public enum State { CLOSED, OPEN }

    /** What the user can be told about the connection. */
    public record Status(State state, Instant lastUsedAt, String lastPurpose) {}

    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile Instant lastUsedAt;
    private volatile String lastPurpose;

    public NetworkGate(Clock clock) {
        this.clock = clock;
    }

    /** Runs {@code work} with the gate open and closes it afterwards, also when the work fails. */
    public <T> T use(String purpose, Supplier<T> work) {
        if (!lock.tryLock()) {
            throw new IllegalArgumentException("Trwa już inne pobieranie danych. Poczekaj, aż się skończy.");
        }
        try {
            lastPurpose = purpose;
            return work.get();
        } finally {
            lastUsedAt = clock.instant();
            lock.unlock();
        }
    }

    public Status status() {
        return new Status(lock.isLocked() ? State.OPEN : State.CLOSED, lastUsedAt, lastPurpose);
    }
}