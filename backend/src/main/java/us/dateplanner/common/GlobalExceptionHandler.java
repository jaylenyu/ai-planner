package us.dateplanner.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.core.MethodParameter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Reproduces the error bodies Nest produced (ValidationPipe + HttpException + SentryExceptionFilter). */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> handleApi(ApiException e) {
        if (e.isMessageOnly()) {
            return ResponseEntity.status(e.getStatus()).body(Map.of("message", e.getMessage()));
        }
        return respond(e.getStatus(), e.getMessage());
    }

    private final Validator validator;
    private final ObjectMapper mapper;

    public GlobalExceptionHandler(Validator validator, ObjectMapper mapper) {
        this.validator = validator;
        this.mapper = mapper;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> handleInvalid(MethodArgumentNotValidException e) {
        Object target = e.getBindingResult().getTarget();
        Comparator<String> byDeclaration = declarationOrder(target == null ? null : target.getClass());
        List<String> messages = e.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(f -> f.getField(), byDeclaration))
                .map(f -> f.getDefaultMessage() != null ? f.getDefaultMessage() : f.getField() + " is invalid")
                .toList();
        return respond(HttpStatus.BAD_REQUEST, messages);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<Map<String, Object>> handleMethodValidation(HandlerMethodValidationException e) {
        List<String> messages = e.getAllErrors().stream()
                .map(err -> err.getDefaultMessage() != null ? err.getDefaultMessage() : "invalid value")
                .toList();
        return respond(HttpStatus.BAD_REQUEST, messages);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> handleUnreadable(HttpMessageNotReadableException e, HttpServletRequest request) {
        Throwable cause = e.getCause();
        if (cause instanceof UnrecognizedPropertyException upe) {
            // class-validator forbidNonWhitelisted wording
            return respond(HttpStatus.BAD_REQUEST, List.of("property " + upe.getPropertyName() + " should not exist"));
        }
        if (cause instanceof MismatchedInputException mie && !mie.getPath().isEmpty()
                && mie.getPath().get(mie.getPath().size() - 1).getFieldName() != null) {
            String field = mie.getPath().get(mie.getPath().size() - 1).getFieldName();
            String what = typeMessage(mie.getTargetType());
            if (what != null) {
                return respond(HttpStatus.BAD_REQUEST, List.of(field + " " + what));
            }
        }
        if (cause == null && e.getMessage() != null && e.getMessage().startsWith("Required request body is missing")) {
            // Nest's ValidationPipe validates an absent body as {} and answers with the per-field messages.
            return emptyBodyValidation(request).orElseGet(() -> respond(HttpStatus.BAD_REQUEST, "Bad Request"));
        }
        return respond(HttpStatus.BAD_REQUEST, "Bad Request");
    }

    /** Non-JSON bodies: Nest's body parser leaves req.body empty, so ValidationPipe reports the missing fields. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, Object>> handleUnsupportedMediaType(HttpMediaTypeNotSupportedException e,
                                                                   HttpServletRequest request) {
        return emptyBodyValidation(request)
                .orElseGet(() -> respond(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported Media Type"));
    }

    private static String typeMessage(Class<?> target) {
        if (target == null) return null;
        if (CharSequence.class.isAssignableFrom(target)) return "must be a string";
        if (target == Boolean.class || target == boolean.class) return "must be a boolean value";
        if (Number.class.isAssignableFrom(target) || (target.isPrimitive() && target != char.class)) {
            return "must be a number conforming to the specified constraints";
        }
        return null;
    }

    private java.util.Optional<ResponseEntity<Map<String, Object>>> emptyBodyValidation(HttpServletRequest request) {
        Object handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
        if (!(handler instanceof HandlerMethod hm)) return java.util.Optional.empty();
        for (MethodParameter p : hm.getMethodParameters()) {
            if (!p.hasParameterAnnotation(RequestBody.class)) continue;
            Class<?> type = p.getParameterType();
            if (Map.class.isAssignableFrom(type) || type == Object.class) return java.util.Optional.empty();
            try {
                Object empty = mapper.convertValue(new HashMap<String, Object>(), type);
                Set<ConstraintViolation<Object>> violations = validator.validate(empty);
                if (violations.isEmpty()) return java.util.Optional.empty();
                Comparator<String> byDeclaration = declarationOrder(type);
                List<String> messages = violations.stream()
                        .sorted(Comparator.comparing(v -> v.getPropertyPath().toString(), byDeclaration))
                        .map(ConstraintViolation::getMessage)
                        .toList();
                return java.util.Optional.of(respond(HttpStatus.BAD_REQUEST, messages));
            } catch (RuntimeException ex) {
                return java.util.Optional.empty();
            }
        }
        return java.util.Optional.empty();
    }

    /** class-validator reports properties in declaration order; Hibernate Validator's order is unspecified. */
    private static Comparator<String> declarationOrder(Class<?> type) {
        List<String> names = new ArrayList<>();
        if (type != null) {
            for (Field f : type.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()) names.add(f.getName());
            }
        }
        return Comparator.comparingInt(n -> {
            int i = names.indexOf(n);
            return i < 0 ? Integer.MAX_VALUE : i;
        });
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    ResponseEntity<Map<String, Object>> handleBadParam(Exception e) {
        return respond(HttpStatus.BAD_REQUEST, "Bad Request");
    }

    @ExceptionHandler({NoResourceFoundException.class, HttpRequestMethodNotSupportedException.class})
    ResponseEntity<Map<String, Object>> handleNotFound(Exception e, HttpServletRequest request) {
        // Nest answers 404 "Cannot METHOD /path" for both unknown routes and wrong methods.
        return respond(HttpStatus.NOT_FOUND, "Cannot " + request.getMethod() + " " + request.getRequestURI());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> handleOther(Exception e) {
        log.error("Unhandled exception", e);
        // Nest's SentryExceptionFilter returns only {message} for non-HttpException errors.
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "서버 오류가 발생했습니다."));
    }

    private static ResponseEntity<Map<String, Object>> respond(HttpStatus status, Object message) {
        return ResponseEntity.status(status).body(ErrorBodies.of(status, message));
    }
}
