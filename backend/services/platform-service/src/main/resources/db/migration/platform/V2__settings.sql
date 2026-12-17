-- F-04: company settings and personal preferences (project_plan.md F-04).

-- Exactly one row: the organization's profile and its display defaults.
CREATE TABLE company_settings (
    id                uuid         NOT NULL PRIMARY KEY,
    name              varchar(200) NOT NULL,
    website           varchar(300),
    industry          varchar(40),
    address_line1     varchar(200),
    address_line2     varchar(200),
    city              varchar(100),
    region            varchar(100),                         -- state or province
    postal_code       varchar(20),
    country           varchar(2),                            -- ISO 3166-1 alpha-2
    time_zone         varchar(64)  NOT NULL,                -- IANA, e.g. Asia/Kolkata
    language          varchar(10)  NOT NULL,                -- en-IN, en-GB, en-US, hi-IN
    date_format       varchar(12)  NOT NULL,
    time_format       varchar(3)   NOT NULL,
    logo_key          varchar(300),                         -- common-storage key, never a path
    logo_content_type varchar(20),
    created_at        timestamptz  NOT NULL,
    created_by        uuid         NOT NULL,
    updated_at        timestamptz  NOT NULL,
    updated_by        uuid         NOT NULL,
    version           bigint       NOT NULL,
    deleted_at        timestamptz,
    CONSTRAINT ck_company_settings_date_format
        CHECK (date_format IN ('DD_MM_YYYY', 'MM_DD_YYYY', 'YYYY_MM_DD', 'DD_MMM_YYYY')),
    CONSTRAINT ck_company_settings_time_format CHECK (time_format IN ('H24', 'H12'))
);

-- A person's own display choices; an empty column means "use the company default".
CREATE TABLE user_preference (
    user_id     uuid        NOT NULL PRIMARY KEY,           -- identity-service's user id
    time_zone   varchar(64),
    language    varchar(10),
    date_format varchar(12),
    time_format varchar(3),
    updated_at  timestamptz NOT NULL,
    version     bigint      NOT NULL DEFAULT 0,
    CONSTRAINT ck_user_preference_date_format
        CHECK (date_format IN ('DD_MM_YYYY', 'MM_DD_YYYY', 'YYYY_MM_DD', 'DD_MMM_YYYY')),
    CONSTRAINT ck_user_preference_time_format CHECK (time_format IN ('H24', 'H12'))
);
