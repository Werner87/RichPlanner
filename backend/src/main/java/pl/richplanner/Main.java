package pl.richplanner;

import java.io.IOException;
import java.nio.file.Path;
import pl.richplanner.api.LocalApiServer;
import pl.richplanner.infra.db.Database;

/**
 * Entry point of the local backend. Started by the desktop shell as a child process.
 *
 * <p>Protocol with the shell: the token comes in the {@code RICHPLANNER_TOKEN} environment variable,
 * the chosen port is printed as {@code RICHPLANNER_READY <port>} on stdout, and the process exits
 * when its stdin is closed (i.e. when the shell dies).
 */
public final class Main {

    private Main() {}

    public static void main(String[] args) throws IOException {
        String token = System.getenv("RICHPLANNER_TOKEN");
        if (token == null || token.isBlank()) {
            System.err.println("RICHPLANNER_TOKEN is required");
            System.exit(2);
            return;
        }

        String dataDir = System.getenv().getOrDefault("RICHPLANNER_DATA_DIR", "data");
        // A restore chosen in the app is applied here, before the database is opened.
        if (pl.richplanner.app.BackupService.applyPending(Path.of(dataDir), java.time.Clock.systemUTC())) {
            System.err.println("Restored data from a backup; the previous data is in backups-auto.");
        }
        Database database = Database.open(Path.of(dataDir, "richplanner.db"));

        LocalApiServer server = LocalApiServer.start(token, database, Path.of(dataDir));
        System.out.println("RICHPLANNER_READY " + server.port());
        System.out.flush();

        Thread watcher = new Thread(() -> {
            try {
                while (System.in.read() != -1) {
                    // discard; we only care about EOF
                }
            } catch (IOException ignored) {
                // treat as EOF
            }
            server.stop();
            System.exit(0);
        }, "parent-watcher");
        watcher.setDaemon(true);
        watcher.start();
    }
}
