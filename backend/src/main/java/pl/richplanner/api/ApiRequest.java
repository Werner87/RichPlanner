package pl.richplanner.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import java.util.Map;

/** A request as seen by a handler: path parameters and the raw body, parsed on demand. */
record ApiRequest(String method, String path, Map<String, String> pathParams, byte[] body) {

    long id(String name) {
        String value = pathParams.get(name);
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Nieprawidłowy identyfikator: " + value);
        }
    }

    <T> T body(Class<T> type) {
        if (body.length == 0) {
            throw ApiException.badRequest("Brak treści żądania.");
        }
        try {
            return Json.MAPPER.readValue(body, type);
        } catch (JsonProcessingException e) {
            throw ApiException.badRequest("Nieprawidłowe dane żądania.");
        } catch (java.io.IOException e) {
            throw ApiException.badRequest("Nie udało się odczytać żądania.");
        }
    }
}
