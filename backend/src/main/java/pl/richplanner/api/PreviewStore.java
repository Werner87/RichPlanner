package pl.richplanner.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import pl.richplanner.app.FilePreview;

/**
 * Keeps import previews in memory between "preview" and "commit", so the commit always applies exactly
 * what the user was shown and the client cannot send its own data to be stored. Oldest previews are
 * dropped past a small limit; nothing is persisted.
 */
final class PreviewStore {

    private static final int MAX_PREVIEWS = 20;

    private final Map<String, FilePreview> previews = new LinkedHashMap<>();

    synchronized String put(FilePreview preview) {
        String id = UUID.randomUUID().toString();
        previews.put(id, preview);
        while (previews.size() > MAX_PREVIEWS) {
            String oldest = previews.keySet().iterator().next();
            previews.remove(oldest);
        }
        return id;
    }

    synchronized FilePreview get(String id) {
        return previews.get(id);
    }

    synchronized void remove(String id) {
        previews.remove(id);
    }
}
