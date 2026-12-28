package com.banking.exception;

import jakarta.servlet.http.HttpServletRequest;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BankingException.class)
    ResponseEntity<ApiError> handleDomain(BankingException exception, HttpServletRequest request) {
        String referenceId = exception instanceof RiskRuleViolationException risk ? risk.getReferenceId() : null;
        var response = ResponseEntity.status(exception.getStatus());
        if (exception instanceof LoginFailure failure && failure.getRetryAfterSeconds() > 0) {
            response.header("Retry-After", Long.toString(failure.getRetryAfterSeconds()));
        }
        return response.body(
                ApiError.of(exception.getStatus(), exception.getMessage(), request.getRequestURI(), referenceId));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException exception, HttpServletRequest request) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .sorted().collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(ApiError.of(HttpStatus.BAD_REQUEST, message, request.getRequestURI(), null));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> handleInvalidBody(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(
                ApiError.of(HttpStatus.BAD_REQUEST, "Invalid request body", request.getRequestURI(), null));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> handleOther(Exception exception, HttpServletRequest request) {
        if (!(exception instanceof ErrorResponse error)) {
            log.error("Unhandled API error on {}", request.getRequestURI(), exception);
            return ResponseEntity.internalServerError().body(ApiError.of(
                    HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request.getRequestURI(), null));
        }
        HttpStatusCode statusCode = error.getStatusCode();
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        return ResponseEntity.status(status).headers(error.getHeaders()).body(
                ApiError.of(status, error.getBody().getDetail(), request.getRequestURI(), null));
    }
}
