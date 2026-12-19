package com.incidentplatform.api;

import com.incidentplatform.application.ManagementException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.util.Comparator;
import java.util.List;

@RestControllerAdvice
@Profile("local-management")
class ManagementProblems extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ManagementProblems.class);

    @ExceptionHandler(ManagementException.class)
    ProblemDetail handleManagement(ManagementException ex) {
        return switch (ex.kind()) {
            case INVALID_INPUT -> problem(HttpStatus.BAD_REQUEST, "invalid-input", ex.getMessage());
            case NOT_FOUND -> problem(HttpStatus.NOT_FOUND, "not-found", ex.getMessage());
            case DUPLICATE_EMAIL -> problem(HttpStatus.CONFLICT, "duplicate-email", ex.getMessage());
            case CONFLICT -> problem(HttpStatus.CONFLICT, "conflict", ex.getMessage());
            case UNAUTHENTICATED -> problem(HttpStatus.UNAUTHORIZED, "unauthenticated", ex.getMessage());
            case FORBIDDEN -> problem(HttpStatus.FORBIDDEN, "forbidden", ex.getMessage());
        };
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        var errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new Violation(error.getField(), error.getDefaultMessage()))
                .sorted(Comparator.comparing(Violation::field).thenComparing(Violation::message))
                .toList();
        return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex.isForReturnValue()) {
            return handleExceptionInternal(ex, unexpected(ex), headers, status, request);
        }
        var errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream().map(error ->
                        new Violation(result.getMethodParameter().getParameterName(), error.getDefaultMessage())))
                .sorted(Comparator.comparing(Violation::field).thenComparing(Violation::message))
                .toList();
        return handleExceptionInternal(ex, validationProblem(errors), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return handleExceptionInternal(ex, problem(HttpStatus.BAD_REQUEST, "malformed-json",
                "The request body is missing or contains invalid JSON or values."), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String field = ex instanceof MethodArgumentTypeMismatchException mismatch
                ? mismatch.getName() : ex.getPropertyName();
        var body = validationProblem(List.of(new Violation(field, "has an invalid value")));
        return handleExceptionInternal(ex, body, headers, status, request);
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception ex) {
        LOG.error("Unexpected management request failure ({})", ex.getClass().getSimpleName());
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "An unexpected server error occurred.");
    }

    private static ProblemDetail validationProblem(List<Violation> violations) {
        var problem = problem(HttpStatus.BAD_REQUEST, "validation", "Request validation failed.");
        problem.setProperty("errors", violations);
        return problem;
    }

    private static ProblemDetail problem(HttpStatus status, String type, String detail) {
        var problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:incident-management:problem:" + type));
        return problem;
    }

    private record Violation(String field, String message) {}
}
