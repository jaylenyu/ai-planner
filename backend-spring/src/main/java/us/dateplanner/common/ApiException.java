package us.dateplanner.common;

import org.springframework.http.HttpStatus;

/**
 * Equivalent of Nest's HttpException subclasses. Rendered as
 * {"statusCode":..,"message":"..","error":"<reason phrase>"}.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    private final boolean messageOnly;

    public ApiException(HttpStatus status, String message) {
        this(status, message, false);
    }

    private ApiException(HttpStatus status, String message, boolean messageOnly) {
        super(message);
        this.status = status;
        this.messageOnly = messageOnly;
    }

    /** True for Nest's `new HttpException("msg", status)`, whose body is just {message}. */
    public boolean isMessageOnly() {
        return messageOnly;
    }

    /** `new HttpException(message, 429)` in Nest: body is {message} only. */
    public static ApiException tooManyRequests(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, message, true);
    }

    public HttpStatus getStatus() {
        return status;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    public static ApiException unauthorized(String message) {
        return new ApiException(HttpStatus.UNAUTHORIZED, message);
    }

    public static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(HttpStatus.NOT_FOUND, message);
    }

    public static ApiException conflict(String message) {
        return new ApiException(HttpStatus.CONFLICT, message);
    }
}
