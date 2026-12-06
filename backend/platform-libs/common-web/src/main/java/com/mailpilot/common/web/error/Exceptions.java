package com.mailpilot.common.web.error;

import org.springframework.http.HttpStatus;

/** Typed API exceptions (reference {@code Exceptions} + plan 14.1 additions). */
public final class Exceptions {

    private Exceptions() {}

    public static final class BadRequestException extends ApiException {
        private static final long serialVersionUID = 1L;

        public BadRequestException(String code, String message) {
            super(HttpStatus.BAD_REQUEST, code, message);
        }
    }

    public static final class NotFoundException extends ApiException {
        private static final long serialVersionUID = 1L;

        public NotFoundException(String message) {
            super(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, message);
        }
    }

    public static final class ConflictException extends ApiException {
        private static final long serialVersionUID = 1L;

        public ConflictException(String code, String message) {
            super(HttpStatus.CONFLICT, code, message);
        }
    }

    public static final class PermissionDeniedException extends ApiException {
        private static final long serialVersionUID = 1L;

        public PermissionDeniedException(String code, String message) {
            super(HttpStatus.FORBIDDEN, code, message);
        }

        public PermissionDeniedException(String message) {
            this(ErrorCodes.PERMISSION_DENIED, message);
        }
    }

    /** A request that is well-formed but breaks a business rule (HTTP 422). */
    public static final class BusinessRuleException extends ApiException {
        private static final long serialVersionUID = 1L;

        public BusinessRuleException(String code, String message) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
        }
    }

    public static final class QuotaExceededException extends ApiException {
        private static final long serialVersionUID = 1L;

        public QuotaExceededException(String message) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCodes.QUOTA_EXCEEDED, message);
        }
    }

    public static final class ExternalServiceUnavailableException extends ApiException {
        private static final long serialVersionUID = 1L;

        public ExternalServiceUnavailableException(String message) {
            super(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.PROVIDER_UNAVAILABLE, message);
        }
    }
}
