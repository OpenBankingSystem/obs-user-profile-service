package ua.obs.userprofile.interfaces.http.exception;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import ua.obs.userprofile.application.DependencyUnavailable;
import ua.obs.userprofile.domain.InvalidValue;
import ua.obs.userprofile.domain.NotFound;
import ua.obs.userprofile.domain.Rejection;

/** The body is always {"code": ...}: no request content, no token, no exception text. */
@RestControllerAdvice
public class ClientHttpErrors {
    @ExceptionHandler(ClientHttpFailure.class)
    ResponseEntity<Map<String, String>> client(ClientHttpFailure ex) {
        return error(ex.status(), ex.code());
    }

    /** Conflicts of version, key or existence are all 409: reload, then send a new request with a new key. */
    @ExceptionHandler(Rejection.class)
    ResponseEntity<Map<String, String>> rejected(Rejection ex) {
        int status = switch (ex) {
            case InvalidValue invalid -> 400;
            case NotFound missing -> 404;
            default -> 409;
        };
        return error(status, ex.code());
    }

    @ExceptionHandler(DependencyUnavailable.class)
    ResponseEntity<Map<String, String>> unavailable(DependencyUnavailable ex) {
        return error(503, ex.code());
    }

    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<Map<String, String>> database(DataAccessException ex) {
        return error(503, "STORE_UNAVAILABLE");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingRequestHeaderException.class, MethodArgumentNotValidException.class})
    ResponseEntity<Map<String, String>> malformed(Exception ex) {
        return error(400, "INVALID_REQUEST");
    }

    private static ResponseEntity<Map<String, String>> error(int status, String code) {
        var builder = ResponseEntity.status(status).header("Cache-Control", "no-store");
        if (status == 401) builder.header("WWW-Authenticate", "Bearer");
        return builder.body(Map.of("code", code));
    }
}
