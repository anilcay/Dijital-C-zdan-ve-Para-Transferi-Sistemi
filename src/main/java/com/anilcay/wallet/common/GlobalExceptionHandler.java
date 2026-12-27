package com.anilcay.wallet.common;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.MismatchedInputException;

/** The only place that turns exceptions into responses. Exception messages are never sent to the client. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** One element of the "errors" list. */
    record InvalidField(String field, String message) {
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(ApiException e, HttpServletRequest request) {
        if (e.getInvalidField() != null) {
            return respondInvalid(List.of(new InvalidField(e.getInvalidField(), e.getMessage())), request);
        }
        return respond(e.getErrorCode(), request);
    }

    // --- 400 ---

    /** A field of a {@code @Valid} request body breaks a rule. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(MethodArgumentNotValidException e, HttpServletRequest request) {
        List<InvalidField> errors = e.getBindingResult().getFieldErrors().stream()
                .map(error -> new InvalidField(error.getField(), error.getDefaultMessage()))
                .toList();
        return respondInvalid(errors, request);
    }

    /** A constraint on a controller parameter, for example a query parameter, is broken. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(HandlerMethodValidationException e, HttpServletRequest request) {
        List<InvalidField> errors = e.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> toInvalidField(error, result.getMethodParameter().getParameterName())))
                .toList();
        return respondInvalid(errors, request);
    }

    private static InvalidField toInvalidField(MessageSourceResolvable error, String parameterName) {
        // When such a method also has a @Valid body, the errors of the body fields arrive here too.
        String field = error instanceof FieldError fieldError ? fieldError.getField() : parameterName;
        return new InvalidField(field, error.getDefaultMessage());
    }

    /** A parameter has the wrong type, for example {@code page=abc}. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(MethodArgumentTypeMismatchException e, HttpServletRequest request) {
        return respondInvalid(List.of(new InvalidField(e.getName(), "has an invalid value")), request);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(HttpMessageNotReadableException e, HttpServletRequest request) {
        // Correct JSON with a wrong type in one field, such as {"amount": "abc"}, is that field's error.
        if (e.getCause() instanceof MismatchedInputException mismatch && !mismatch.getPath().isEmpty()) {
            String field = mismatch.getPath().getFirst().getPropertyName();
            return respondInvalid(List.of(new InvalidField(field, "has the wrong type")), request);
        }
        return respond(ErrorCode.MALFORMED_REQUEST, request);
    }

    /** Idempotency-Key is the only header the API requires. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(MissingRequestHeaderException e, HttpServletRequest request) {
        return respond(ErrorCode.IDEMPOTENCY_KEY_INVALID, request);
    }

    /** Spring Security's firewall refused a suspicious path or header, such as "//" in the path. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(RequestRejectedException e) {
        // No "instance" here: a rejected path is not always a valid URI.
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem(ErrorCode.MALFORMED_REQUEST));
    }

    // --- 401, 404, 405, 406, 415 ---

    /** Reached through the entry point in {@link SecurityConfig}: the token is missing, broken or expired. */
    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(AuthenticationException e, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return respond(ErrorCode.UNAUTHORIZED, headers, request);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(NoResourceFoundException e, HttpServletRequest request) {
        return respond(ErrorCode.NOT_FOUND, request);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(HttpRequestMethodNotSupportedException e, HttpServletRequest request) {
        return respond(ErrorCode.METHOD_NOT_ALLOWED, e.getHeaders(), request);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(HttpMediaTypeNotAcceptableException e, HttpServletRequest request) {
        return respond(ErrorCode.NOT_ACCEPTABLE, request);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(HttpMediaTypeNotSupportedException e, HttpServletRequest request) {
        return respond(ErrorCode.UNSUPPORTED_MEDIA_TYPE, e.getHeaders(), request);
    }

    // --- 500 ---

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(Exception e, HttpServletRequest request) {
        log.error("Unexpected error", e);
        return respond(ErrorCode.INTERNAL_ERROR, request);
    }

    // --- Building the response ---

    private static ResponseEntity<ProblemDetail> respond(ErrorCode errorCode, HttpServletRequest request) {
        return respond(errorCode, HttpHeaders.EMPTY, request);
    }

    private static ResponseEntity<ProblemDetail> respond(
            ErrorCode errorCode, HttpHeaders headers, HttpServletRequest request) {
        return respond(problem(errorCode), headers, request);
    }

    private static ResponseEntity<ProblemDetail> respondInvalid(
            List<InvalidField> errors, HttpServletRequest request) {
        ProblemDetail problem = problem(ErrorCode.VALIDATION_ERROR);
        problem.setProperty("errors", errors);
        return respond(problem, HttpHeaders.EMPTY, request);
    }

    private static ResponseEntity<ProblemDetail> respond(
            ProblemDetail problem, HttpHeaders headers, HttpServletRequest request) {
        problem.setInstance(URI.create(request.getRequestURI()));
        // Set explicitly, so the client gets problem+json whatever its Accept header says.
        return ResponseEntity.status(problem.getStatus())
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static ProblemDetail problem(ErrorCode errorCode) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.getStatus(), errorCode.getDetail());
        problem.setType(URI.create("about:blank"));
        problem.setProperty("code", errorCode.name());
        return problem;
    }
}
