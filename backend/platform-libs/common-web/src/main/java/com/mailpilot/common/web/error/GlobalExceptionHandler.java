package com.mailpilot.common.web.error;

import com.mailpilot.common.web.trace.TraceIds;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Renders every error as the standard envelope (ADR 0004). Lowest precedence, so a service can add
 * its own advice for special cases. Never leaks SQL, stack traces or internal class names.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MailPilotException.class)
    public ResponseEntity<ApiErrorResponse> handleMailPilot(MailPilotException ex) {
        log.debug("Request rejected: {} {}", ex.getCode(), ex.getMessage());
        return respond(ex.getStatus(), ex.toApiError());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleBodyValidation(MethodArgumentNotValidException ex) {
        List<ApiFieldError> details = new ArrayList<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            details.add(new ApiFieldError(fe.getField(), toCode(fe.getCode()), fe.getDefaultMessage()));
        }
        ex.getBindingResult()
                .getGlobalErrors()
                .forEach(ge -> details.add(new ApiFieldError(null, toCode(ge.getCode()), ge.getDefaultMessage())));
        return validationFailed(details);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleParamValidation(HandlerMethodValidationException ex) {
        List<ApiFieldError> details = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String field = result.getMethodParameter().getParameterName();
            result.getResolvableErrors()
                    .forEach(err -> details.add(
                            new ApiFieldError(field, toCode(lastCode(err.getCodes())), err.getDefaultMessage())));
        });
        return validationFailed(details);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        List<ApiFieldError> details = ex.getConstraintViolations().stream()
                .map(v -> new ApiFieldError(
                        clientPath(v.getPropertyPath()),
                        toCode(v.getConstraintDescriptor()
                                .getAnnotation()
                                .annotationType()
                                .getSimpleName()),
                        v.getMessage()))
                .toList();
        return validationFailed(details);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParam(MissingServletRequestParameterException ex) {
        return validationFailed(List.of(new ApiFieldError(ex.getParameterName(), "REQUIRED", "is required")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return validationFailed(List.of(new ApiFieldError(ex.getName(), "INVALID_FORMAT", "has an invalid format")));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadable(HttpMessageNotReadableException ex) {
        return respond(
                HttpStatus.BAD_REQUEST,
                ApiError.of(ErrorCodes.MALFORMED_REQUEST, "Request body is missing or malformed"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResource(NoResourceFoundException ex) {
        return respond(HttpStatus.NOT_FOUND, ApiError.of(ErrorCodes.NOT_FOUND, "Resource not found"));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethod(HttpRequestMethodNotSupportedException ex) {
        return respond(
                HttpStatus.METHOD_NOT_ALLOWED,
                ApiError.of(ErrorCodes.METHOD_NOT_ALLOWED, "Method " + ex.getMethod() + " is not allowed"));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        return respond(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ApiError.of(ErrorCodes.UNSUPPORTED_MEDIA_TYPE, "Content type is not supported"));
    }

    /** An upload bigger than the service's multipart limit (the service checks smaller limits itself). */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleUploadSize(MaxUploadSizeExceededException ex) {
        return respond(HttpStatus.PAYLOAD_TOO_LARGE, ApiError.of("FILE_TOO_LARGE", "The upload is too large"));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleOptimisticLock(OptimisticLockingFailureException ex) {
        return respond(
                HttpStatus.CONFLICT,
                ApiError.of(ErrorCodes.VERSION_CONFLICT, "The record was changed by someone else; reload and retry"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleIntegrity(DataIntegrityViolationException ex) {
        // Only the SQLSTATE is logged: PostgreSQL's message repeats the duplicate value, which may be personal data.
        String sqlState = PostgresErrors.sqlState(ex);
        log.info("Data integrity violation [traceId={}, sqlState={}]", TraceIds.current(), sqlState);
        if (PostgresErrors.UNIQUE_VIOLATION.equals(sqlState)) {
            return respond(HttpStatus.CONFLICT, ApiError.of(ErrorCodes.DUPLICATE, "This record already exists"));
        }
        return respond(
                HttpStatus.CONFLICT, ApiError.of(ErrorCodes.DATA_CONFLICT, "The change conflicts with existing data"));
    }

    /** Deadlocks and serialization failures that survived the caller's retries: the client may try again. */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiErrorResponse> handleLockFailure(DataAccessException ex) {
        log.warn("Lock failure [traceId={}, sqlState={}]", TraceIds.current(), PostgresErrors.sqlState(ex));
        return respond(
                HttpStatus.SERVICE_UNAVAILABLE,
                ApiError.of(ErrorCodes.SERVICE_UNAVAILABLE, "The service is busy. Please try again."));
    }

    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ApiErrorResponse> handleSpringError(ErrorResponseException ex) {
        HttpStatusCode status = ex.getStatusCode();
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String code = resolved != null ? resolved.name() : "HTTP_" + status.value();
        String message = ex.getBody().getDetail() != null ? ex.getBody().getDetail() : code;
        return respond(status, ApiError.of(code, message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unhandled exception [traceId={}]", TraceIds.current(), ex);
        return respond(
                HttpStatus.INTERNAL_SERVER_ERROR,
                ApiError.of(ErrorCodes.INTERNAL_ERROR, "Something went wrong. Quote the traceId when reporting it."));
    }

    private ResponseEntity<ApiErrorResponse> validationFailed(List<ApiFieldError> details) {
        return respond(
                HttpStatus.BAD_REQUEST, new ApiError(ErrorCodes.VALIDATION_FAILED, "Validation failed", details));
    }

    private static ResponseEntity<ApiErrorResponse> respond(HttpStatusCode status, ApiError error) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(error));
    }

    /** "NotBlank" → "NOT_BLANK". */
    static String toCode(String constraintName) {
        if (constraintName == null || constraintName.isBlank()) {
            return "INVALID";
        }
        return constraintName.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }

    /** "list.count" (method.parameter) → "count": clients know parameter names, not Java method names. */
    static String clientPath(Path path) {
        StringBuilder sb = new StringBuilder();
        for (Path.Node node : path) {
            if (node.getKind() == ElementKind.METHOD || node.getKind() == ElementKind.CONSTRUCTOR) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('.');
            }
            sb.append(node.getName());
        }
        return sb.toString();
    }

    private static String lastCode(String[] codes) {
        if (codes == null || codes.length == 0) {
            return null;
        }
        String last = codes[codes.length - 1];
        int dot = last.lastIndexOf('.');
        return dot >= 0 ? last.substring(dot + 1) : last;
    }
}
