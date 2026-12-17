-- Sending domains and senders (D-01). A domain is verified by DNS records MailPilot asks for: an ownership
-- TXT record and a DKIM key (MailPilot makes the key pair; the private key is stored encrypted). SPF and
-- DMARC are checked and advised. Senders are From addresses on verified domains.

CREATE TABLE sending_domain (
    id                   uuid         NOT NULL PRIMARY KEY,
    -- lower-case, ASCII (international names in their xn-- form)
    name                 varchar(253) NOT NULL,
    -- TXT _mailpilot.<name> = "mailpilot-verification=<token>"
    verify_token         varchar(64)  NOT NULL,
    dkim_selector        varchar(63)  NOT NULL,
    dkim_public_key      text         NOT NULL,
    -- encrypted PKCS#8 (common-crypto, context "dkim_key:<id>"); signs mail from D-04 on
    dkim_private_key_enc text         NOT NULL,
    -- who added it: told when it becomes verified or stops passing
    added_by_name        varchar(200) NOT NULL,
    added_by_email       varchar(320),
    -- the last check, written by the checker without changing the version
    status               varchar(20)  NOT NULL DEFAULT 'PENDING'
                         CHECK (status IN ('PENDING', 'VERIFIED', 'NEEDS_ATTENTION')),
    ownership_ok         boolean,
    dkim_ok              boolean,
    spf_ok               boolean,
    dmarc_ok             boolean,
    spf_found            varchar(1000),
    dmarc_found          varchar(1000),
    check_problem        varchar(500),
    last_checked_at      timestamptz,
    verified_at          timestamptz,
    created_at           timestamptz  NOT NULL,
    created_by           uuid         NOT NULL,
    updated_at           timestamptz  NOT NULL,
    updated_by           uuid         NOT NULL,
    version              bigint       NOT NULL,
    deleted_at           timestamptz
);
CREATE UNIQUE INDEX ux_sending_domain_name ON sending_domain (name);

CREATE TABLE sender (
    id          uuid         NOT NULL PRIMARY KEY,
    -- lower-case domain part; the domain is one of sending_domain
    email       varchar(320) NOT NULL,
    name        varchar(100) NOT NULL,
    reply_to    varchar(320),
    domain_id   uuid         NOT NULL REFERENCES sending_domain (id),
    is_default  boolean      NOT NULL DEFAULT false,
    created_at  timestamptz  NOT NULL,
    created_by  uuid         NOT NULL,
    updated_at  timestamptz  NOT NULL,
    updated_by  uuid         NOT NULL,
    version     bigint       NOT NULL,
    deleted_at  timestamptz
);
CREATE UNIQUE INDEX ux_sender_email ON sender (lower(email));
CREATE UNIQUE INDEX ux_sender_default ON sender (is_default) WHERE is_default;
CREATE INDEX ix_sender_domain ON sender (domain_id);

-- Test emails may come from a sender (null: an address typed for the test).
ALTER TABLE test_email ADD COLUMN sender_id uuid REFERENCES sender (id) ON DELETE SET NULL;
