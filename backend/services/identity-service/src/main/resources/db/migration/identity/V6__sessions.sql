-- Sign-in sessions (Spring Session JDBC, spring.session.jdbc.table-name=identity_session).
-- In PostgreSQL so every instance sees them and users can list and end their sessions.

CREATE TABLE identity_session (
    primary_id            char(36)     NOT NULL PRIMARY KEY,
    session_id            char(36)     NOT NULL,
    creation_time         bigint       NOT NULL,
    last_access_time      bigint       NOT NULL,
    max_inactive_interval integer      NOT NULL,
    expiry_time           bigint       NOT NULL,
    principal_name        varchar(100)                          -- user id once signed in
);

CREATE UNIQUE INDEX ux_identity_session_id ON identity_session (session_id);
CREATE INDEX ix_identity_session_expiry ON identity_session (expiry_time);
CREATE INDEX ix_identity_session_principal ON identity_session (principal_name);

CREATE TABLE identity_session_attributes (
    session_primary_id char(36)     NOT NULL REFERENCES identity_session (primary_id) ON DELETE CASCADE,
    attribute_name     varchar(200) NOT NULL,
    attribute_bytes    bytea        NOT NULL,
    PRIMARY KEY (session_primary_id, attribute_name)
);
