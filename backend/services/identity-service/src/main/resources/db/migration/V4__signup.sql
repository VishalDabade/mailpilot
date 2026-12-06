-- Email verification for self-service sign-up (module 3.1). Only the SHA-256 of the token is stored;
-- the token itself travels once, in the verification link.
CREATE TABLE email_verification (
    id         BINARY(16)  NOT NULL,
    user_id    BINARY(16)  NOT NULL,
    token_hash CHAR(64)    NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at    DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY ux_email_verification_token (token_hash),
    KEY ix_email_verification_user (user_id, created_at),
    CONSTRAINT fk_email_verification_user FOREIGN KEY (user_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
