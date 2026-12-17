package com.mailpilot.common.web.error;

import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;

/** The concrete {@link MailPilotException} types, one per HTTP status in ADR 0004. */
public final class Exceptions {

    private Exceptions() {}

    /** 400: request is syntactically fine but invalid (bad parameter, bad query, etc.). */
    public static class BadRequestException extends MailPilotException {
        public BadRequestException(String code, String message) {
            this(code, message, List.of());
        }

        public BadRequestException(String code, String message, List<ApiFieldError> details) {
            super(HttpStatus.BAD_REQUEST, code, message, details);
        }
    }

    /** 403: authenticated but not allowed. */
    public static class PermissionDeniedException extends MailPilotException {
        public PermissionDeniedException(String message) {
            this(ErrorCodes.PERMISSION_DENIED, message);
        }

        public PermissionDeniedException(String code, String message) {
            super(HttpStatus.FORBIDDEN, code, message, List.of());
        }
    }

    /** 404: not found. Also used for records outside the caller's scope, so their existence is never revealed. */
    public static class NotFoundException extends MailPilotException {
        public NotFoundException(String code, String message) {
            super(HttpStatus.NOT_FOUND, code, message, List.of());
        }

        /** {@code NotFoundException.of("Contact")} → code {@code CONTACT_NOT_FOUND}. */
        public static NotFoundException of(String entityName) {
            String code = entityName.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT) + "_NOT_FOUND";
            return new NotFoundException(code, entityName + " not found");
        }
    }

    /** 409: duplicate, version conflict, invalid state transition. */
    public static class ConflictException extends MailPilotException {
        public ConflictException(String code, String message) {
            super(HttpStatus.CONFLICT, code, message, List.of());
        }
    }

    /** 422: request is valid but breaks a business rule (e.g. LEAVE_BALANCE_INSUFFICIENT). */
    public static class BusinessRuleException extends MailPilotException {
        public BusinessRuleException(String code, String message) {
            this(code, message, List.of());
        }

        public BusinessRuleException(String code, String message, List<ApiFieldError> details) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, code, message, details);
        }
    }
}
