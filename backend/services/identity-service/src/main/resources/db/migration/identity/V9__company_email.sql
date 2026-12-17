-- The company's email settings, as platform-service last sent them (Company Settings): invitations,
-- password resets and password-changed notices go out through them when switched on. One row; the
-- password stays encrypted (the key is shared with platform-service).
CREATE TABLE company_email_copy (
    id             uuid         NOT NULL PRIMARY KEY,
    enabled        boolean      NOT NULL,
    from_email     varchar(320),
    from_name      varchar(100),
    reply_to       varchar(320),
    host           varchar(255),
    port           integer,
    security       varchar(10),
    username       varchar(320),
    password_enc   text,
    source_version bigint       NOT NULL,
    updated_at     timestamptz  NOT NULL
);
