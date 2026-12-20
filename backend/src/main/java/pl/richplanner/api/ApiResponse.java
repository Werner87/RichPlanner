package pl.richplanner.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.nio.charset.StandardCharsets;

record ApiResponse(int status, String contentType, byte[] body) {

    static ApiResponse json(Object value) {
        return json(200, value);
    }

    static ApiResponse json(int status, Object value) {
        try {
            return new ApiResponse(status, "application/json; charset=utf-8", Json.MAPPER.writeValueAsBytes(value));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write JSON response", e);
        }
    }

    static ApiResponse error(int status, String message) {
        return json(status, java.util.Map.of("error", message));
    }

    static ApiResponse noContent() {
        return new ApiResponse(204, "application/json", new byte[0]);
    }

    static ApiResponse bytes(String contentType, byte[] body) {
        return new ApiResponse(200, contentType, body);
    }

    static ApiResponse text(int status, String text) {
        return new ApiResponse(status, "text/plain; charset=utf-8", text.getBytes(StandardCharsets.UTF_8));
    }
}
