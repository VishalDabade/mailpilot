-- Module 3.3: signed-in browser sessions, so people can see where they are signed in and sign out
-- elsewhere. A session belongs to one person (any company or staff): every query names user_id.
-- login_key_hash = SHA-256 of "user id:key", the key being Spring's login-time session id, which
-- also reaches the token endpoint, so access tokens can name their session (sid claim).
CREATE TABLE user_session (
    id             BINARY(16)   NOT NULL,
    user_id        BINARY(16)   NOT NULL,
    login_key_hash CHAR(64)     NOT NULL,
    ip             VARCHAR(45)  NULL,
    user_agent     VARCHAR(300) NULL,
    created_at     DATETIME(6)  NOT NULL,
    last_seen_at   DATETIME(6)  NOT NULL,
    ended_at       DATETIME(6)  NULL,
    end_reason     VARCHAR(32)  NULL COMMENT 'SIGNED_OUT, REVOKED, EXPIRED, PASSWORD_RESET, DEACTIVATED',
    PRIMARY KEY (id),
    UNIQUE KEY ux_user_session_login_key (login_key_hash),
    KEY ix_user_session_user (user_id, ended_at, last_seen_at),
    CONSTRAINT fk_user_session_user FOREIGN KEY (user_id) REFERENCES user_account (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci;
