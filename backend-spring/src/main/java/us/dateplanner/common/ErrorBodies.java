package us.dateplanner.common;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** Builds Nest-shaped error bodies: {message, error, statusCode}. */
public final class ErrorBodies {

    private ErrorBodies() {}

    /** message may be a String or a List of Strings (class-validator style). */
    public static Map<String, Object> of(HttpStatus status, Object message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", message);
        body.put("error", status.getReasonPhrase());
        body.put("statusCode", status.value());
        return body;
    }

    /** Nest's bare UnauthorizedException() body: no "error" key. */
    public static Map<String, Object> bareUnauthorized() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Unauthorized");
        body.put("statusCode", 401);
        return body;
    }
}
