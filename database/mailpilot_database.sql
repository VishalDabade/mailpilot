-- =====================================================================================================
-- MailPilot: the whole database in one script
-- =====================================================================================================
-- Creates every table, index, constraint, function and trigger of all six services (identity, platform,
-- audience, content, campaign, delivery) in an EMPTY PostgreSQL 17 database, with:
--   * the rows the migrations themselves insert (the default contact form fields), and
--   * each service's Flyway history (flyway_history_<service>), so the services see the database as up to
--     date and do not run their migrations again.
-- Not included, made by the services at their first start from their own settings: the permission catalog,
-- the default roles, the first Super Admin (BOOTSTRAP_ADMIN_*) and the company settings (COMPANY_*).
--
-- Matches the migrations up to: identity V9, platform V5, audience V14, content V9, campaign V5, delivery V17.
-- Generated 2026-12-21 from a fresh database migrated by the services. When a migration is added later, apply
-- it by starting the service (Flyway runs it on top of this script) or generate this file again.
--
-- How to apply: connect to the existing, EMPTY database as the user MailPilot will use, and run this whole
-- file (pgAdmin, DBeaver, or psql with -v ON_ERROR_STOP=1 -f). This script does not create the database or the
-- user. It runs in one transaction: if anything fails, nothing is saved; run ROLLBACK; before trying again.
-- That user must be allowed to create tables and the pg_trgm extension. If not, as postgres run once:
--   ALTER DATABASE <database> OWNER TO <user>;
-- =====================================================================================================

BEGIN;

-- Checks first, so a problem is said plainly. "current transaction is aborted" further down only repeats that
-- something before it failed: the first error is the one to read. Run ROLLBACK; before trying again.
DO $check$
DECLARE
    found int;
BEGIN
    IF current_setting('server_version_num')::int < 130000 THEN
        RAISE EXCEPTION 'MailPilot script: PostgreSQL % is too old, use version 17', current_setting('server_version');
    END IF;
    SELECT count(*) INTO found FROM pg_catalog.pg_tables WHERE schemaname = 'public';
    IF found > 0 THEN
        RAISE EXCEPTION 'MailPilot script: database "%" is not empty (% tables). Create a new, empty database and run the script there',
            current_database(), found;
    END IF;
    IF NOT has_schema_privilege(current_user, 'public', 'CREATE') THEN
        RAISE EXCEPTION 'MailPilot script: user "%" may not create tables in database "%". As postgres run: ALTER DATABASE % OWNER TO %',
            current_user, current_database(), quote_ident(current_database()), quote_ident(current_user);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_catalog.pg_available_extensions WHERE name = 'pg_trgm') THEN
        RAISE EXCEPTION 'MailPilot script: the pg_trgm extension is not installed on this server (package postgresql-contrib)';
    END IF;
END
$check$;

--
-- PostgreSQL database dump
--


-- Dumped from database version 17.12
-- Dumped by pg_dump version 17.12

SET LOCAL statement_timeout = 0;
SET LOCAL lock_timeout = 0;
SET LOCAL idle_in_transaction_session_timeout = 0;
SET LOCAL client_encoding = 'UTF8';
SET LOCAL standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', true);
SET LOCAL check_function_bodies = false;
SET LOCAL xmloption = content;
SET LOCAL client_min_messages = warning;
SET LOCAL row_security = off;

--
-- Name: pg_trgm; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;


--
-- Name: EXTENSION pg_trgm; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON EXTENSION pg_trgm IS 'text similarity measurement and index searching based on trigrams';


--
-- Name: audience_uuid_v7(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.audience_uuid_v7() RETURNS uuid
    LANGUAGE sql PARALLEL SAFE
    AS $$
SELECT encode(
           set_bit(
               set_bit(
                   overlay(uuid_send(gen_random_uuid())
                           PLACING substring(int8send(floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint) FROM 3)
                           FROM 1 FOR 6),
                   52, 1),
               53, 1),
           'hex')::uuid
$$;


--
-- Name: audit_entry_protect(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.audit_entry_protect() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF TG_OP = 'UPDATE' THEN
        RAISE EXCEPTION 'audit_entry rows cannot be changed';
    END IF;
    IF OLD.occurred_at > now() - interval '365 days' THEN
        RAISE EXCEPTION 'audit_entry rows younger than a year cannot be removed';
    END IF;
    RETURN OLD;
END
$$;


SET LOCAL default_tablespace = '';

SET LOCAL default_table_access_method = heap;

--
-- Name: access_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.access_event (
    id uuid NOT NULL,
    user_id uuid,
    occurred_at timestamp with time zone NOT NULL,
    method character varying(10) NOT NULL,
    path character varying(500) NOT NULL,
    permission character varying(300),
    outcome character varying(20) NOT NULL,
    ip character varying(45),
    CONSTRAINT ck_access_event_outcome CHECK (((outcome)::text = ANY (ARRAY[('DENIED'::character varying)::text, ('UNAUTHENTICATED'::character varying)::text])))
);


--
-- Name: audience_activity; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audience_activity (
    id uuid NOT NULL,
    subject_type character varying(10) NOT NULL,
    subject_id uuid NOT NULL,
    type character varying(40) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    actor_id uuid,
    actor_name character varying(200),
    details jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT audience_activity_subject_type_check CHECK (((subject_type)::text = ANY (ARRAY[('CONTACT'::character varying)::text, ('LIST'::character varying)::text, ('GROUP'::character varying)::text, ('SEGMENT'::character varying)::text])))
);


--
-- Name: audience_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audience_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT audience_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: audience_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audience_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: audit_entry; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.audit_entry (
    id uuid NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    received_at timestamp with time zone NOT NULL,
    source character varying(60) NOT NULL,
    action character varying(20) NOT NULL,
    entity_type character varying(100) NOT NULL,
    entity_id character varying(100) NOT NULL,
    actor_id uuid,
    actor_name character varying(200),
    trace_id character varying(100),
    changes jsonb DEFAULT '[]'::jsonb NOT NULL,
    CONSTRAINT audit_entry_action_check CHECK (((action)::text = ANY (ARRAY[('CREATE'::character varying)::text, ('UPDATE'::character varying)::text, ('SOFT_DELETE'::character varying)::text, ('RESTORE'::character varying)::text, ('DELETE'::character varying)::text, ('REVEAL'::character varying)::text, ('EXPORT'::character varying)::text, ('VIEW'::character varying)::text])))
);


--
-- Name: bounce_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.bounce_event (
    id uuid NOT NULL,
    kind character varying(9) NOT NULL,
    email character varying(320) NOT NULL,
    message_id uuid,
    job_id uuid,
    campaign_id uuid,
    provider_id uuid,
    from_domain character varying(253),
    status_code character varying(12),
    diagnostic character varying(1000),
    source character varying(7) NOT NULL,
    source_ref character varying(400) NOT NULL,
    suppressed boolean DEFAULT false NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    created_at timestamp with time zone NOT NULL,
    CONSTRAINT bounce_event_kind_check CHECK (((kind)::text = ANY (ARRAY[('HARD'::character varying)::text, ('SOFT'::character varying)::text, ('BLOCKED'::character varying)::text, ('COMPLAINT'::character varying)::text]))),
    CONSTRAINT bounce_event_source_check CHECK (((source)::text = ANY (ARRAY[('SMTP'::character varying)::text, ('MAILBOX'::character varying)::text, ('WEBHOOK'::character varying)::text])))
);


--
-- Name: bounce_mailbox; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.bounce_mailbox (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    host character varying(255) NOT NULL,
    port integer NOT NULL,
    security character varying(10) NOT NULL,
    username character varying(320) NOT NULL,
    password_enc text,
    folder character varying(200) DEFAULT 'INBOX'::character varying NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    uid_validity bigint,
    last_uid bigint,
    checked_at timestamp with time zone,
    check_ok boolean,
    check_message character varying(500),
    reports_found integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    replies_found integer DEFAULT 0 NOT NULL,
    auth_method character varying(10) DEFAULT 'PASSWORD'::character varying NOT NULL,
    ms_tenant character varying(100),
    ms_client_id character varying(100),
    graph_cursor text,
    CONSTRAINT bounce_mailbox_auth_method_check CHECK (((auth_method)::text = ANY ((ARRAY['PASSWORD'::character varying, 'MICROSOFT'::character varying, 'GRAPH'::character varying])::text[]))),
    CONSTRAINT bounce_mailbox_port_check CHECK (((port >= 1) AND (port <= 65535))),
    CONSTRAINT bounce_mailbox_security_check CHECK (((security)::text = ANY (ARRAY[('NONE'::character varying)::text, ('STARTTLS'::character varying)::text, ('SSL'::character varying)::text])))
);


--
-- Name: campaign; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.campaign (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    description character varying(1000),
    type character varying(20) DEFAULT 'REGULAR'::character varying NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    recipients jsonb DEFAULT '{}'::jsonb NOT NULL,
    recipients_estimate integer,
    recipients_summary character varying(300),
    sender_id uuid,
    from_name character varying(100),
    from_email character varying(320),
    reply_to character varying(320),
    subject character varying(300),
    preview_text character varying(300),
    send_mode character varying(10) DEFAULT 'NOW'::character varying NOT NULL,
    scheduled_at timestamp with time zone,
    time_zone character varying(64),
    content_id uuid,
    owner_name character varying(200) NOT NULL,
    updated_by_name character varying(200) NOT NULL,
    archived_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    owner_email character varying(320),
    send_id uuid,
    send_requested_at timestamp with time zone,
    sending_started_at timestamp with time zone,
    sent_at timestamp with time zone,
    recipients_total integer,
    sent_count integer,
    failed_count integer,
    failure_reason character varying(500),
    own_contacts_of uuid,
    track_opens boolean DEFAULT true NOT NULL,
    track_clicks boolean DEFAULT true NOT NULL,
    CONSTRAINT campaign_check CHECK ((((send_mode)::text = 'NOW'::text) OR (scheduled_at IS NOT NULL))),
    CONSTRAINT campaign_send_mode_check CHECK (((send_mode)::text = ANY (ARRAY[('NOW'::character varying)::text, ('SCHEDULED'::character varying)::text]))),
    CONSTRAINT campaign_status_check CHECK (((status)::text = ANY (ARRAY[('DRAFT'::character varying)::text, ('SCHEDULED'::character varying)::text, ('PROCESSING'::character varying)::text, ('SENDING'::character varying)::text, ('SENT'::character varying)::text, ('PAUSED'::character varying)::text, ('CANCELLED'::character varying)::text, ('FAILED'::character varying)::text]))),
    CONSTRAINT campaign_type_check CHECK (((type)::text = 'REGULAR'::text))
);


--
-- Name: campaign_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.campaign_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT campaign_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: campaign_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.campaign_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: campaign_unsubscribe; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.campaign_unsubscribe (
    campaign_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    occurred_at timestamp with time zone NOT NULL
);


--
-- Name: company_email; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.company_email (
    id uuid NOT NULL,
    enabled boolean DEFAULT false NOT NULL,
    from_email character varying(320),
    from_name character varying(100),
    reply_to character varying(320),
    host character varying(255),
    port integer,
    security character varying(10),
    username character varying(320),
    password_enc text,
    last_test_at timestamp with time zone,
    last_test_ok boolean,
    last_test_message character varying(500),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT company_email_port_check CHECK (((port >= 1) AND (port <= 65535))),
    CONSTRAINT company_email_security_check CHECK (((security)::text = ANY (ARRAY[('NONE'::character varying)::text, ('STARTTLS'::character varying)::text, ('SSL'::character varying)::text])))
);


--
-- Name: company_email_copy; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.company_email_copy (
    id uuid NOT NULL,
    enabled boolean NOT NULL,
    from_email character varying(320),
    from_name character varying(100),
    reply_to character varying(320),
    host character varying(255),
    port integer,
    security character varying(10),
    username character varying(320),
    password_enc text,
    source_version bigint NOT NULL,
    updated_at timestamp with time zone NOT NULL
);


--
-- Name: company_settings; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.company_settings (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    website character varying(300),
    industry character varying(40),
    address_line1 character varying(200),
    address_line2 character varying(200),
    city character varying(100),
    region character varying(100),
    postal_code character varying(20),
    country character varying(2),
    time_zone character varying(64) NOT NULL,
    language character varying(10) NOT NULL,
    date_format character varying(12) NOT NULL,
    time_format character varying(3) NOT NULL,
    logo_key character varying(300),
    logo_content_type character varying(20),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_company_settings_date_format CHECK (((date_format)::text = ANY (ARRAY[('DD_MM_YYYY'::character varying)::text, ('MM_DD_YYYY'::character varying)::text, ('YYYY_MM_DD'::character varying)::text, ('DD_MMM_YYYY'::character varying)::text]))),
    CONSTRAINT ck_company_settings_time_format CHECK (((time_format)::text = ANY (ARRAY[('H24'::character varying)::text, ('H12'::character varying)::text])))
);


--
-- Name: contact; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact (
    id uuid NOT NULL,
    email character varying(254) NOT NULL,
    first_name character varying(100),
    last_name character varying(100),
    phone character varying(40),
    company character varying(200),
    country character varying(2),
    city character varying(100),
    date_of_birth date,
    status character varying(16) NOT NULL,
    status_changed_at timestamp with time zone NOT NULL,
    source character varying(10) NOT NULL,
    consent_at timestamp with time zone,
    custom jsonb DEFAULT '{}'::jsonb NOT NULL,
    owner_name character varying(200) NOT NULL,
    search_text text GENERATED ALWAYS AS (lower((((((((email)::text || ' '::text) || (COALESCE(first_name, ''::character varying))::text) || ' '::text) || (COALESCE(last_name, ''::character varying))::text) || ' '::text) || (COALESCE(company, ''::character varying))::text))) STORED,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    job_title character varying(100),
    state character varying(100),
    CONSTRAINT contact_source_check CHECK (((source)::text = ANY (ARRAY[('MANUAL'::character varying)::text, ('IMPORT'::character varying)::text, ('FORM'::character varying)::text, ('API'::character varying)::text]))),
    CONSTRAINT contact_status_check CHECK (((status)::text = ANY (ARRAY[('SUBSCRIBED'::character varying)::text, ('UNSUBSCRIBED'::character varying)::text, ('PENDING'::character varying)::text, ('BOUNCED'::character varying)::text, ('COMPLAINED'::character varying)::text, ('SUPPRESSED'::character varying)::text])))
);


--
-- Name: contact_bulk_action; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_bulk_action (
    id uuid NOT NULL,
    action character varying(20) NOT NULL,
    params jsonb NOT NULL,
    description character varying(500) NOT NULL,
    selection character varying(300) NOT NULL,
    status character varying(9) NOT NULL,
    total_count integer NOT NULL,
    next_position integer DEFAULT 0 NOT NULL,
    changed_count integer DEFAULT 0 NOT NULL,
    skipped_count integer DEFAULT 0 NOT NULL,
    message character varying(500),
    cancel_requested boolean DEFAULT false NOT NULL,
    actor jsonb NOT NULL,
    owner_name character varying(200) NOT NULL,
    owner_email character varying(254),
    notify boolean NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    version bigint NOT NULL,
    CONSTRAINT contact_bulk_action_action_check CHECK (((action)::text = ANY (ARRAY[('STATUS'::character varying)::text, ('ADD_TAGS'::character varying)::text, ('REMOVE_TAGS'::character varying)::text, ('SET_FIELD'::character varying)::text, ('OWNER'::character varying)::text, ('DELETE'::character varying)::text, ('ADD_TO_LIST'::character varying)::text, ('REMOVE_FROM_LIST'::character varying)::text, ('MOVE_TO_LIST'::character varying)::text, ('ADD_TO_GROUP'::character varying)::text, ('REMOVE_FROM_GROUP'::character varying)::text, ('MOVE_TO_GROUP'::character varying)::text, ('SUPPRESS'::character varying)::text]))),
    CONSTRAINT contact_bulk_action_status_check CHECK (((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text, ('DONE'::character varying)::text, ('FAILED'::character varying)::text, ('CANCELLED'::character varying)::text])))
);


--
-- Name: contact_bulk_target; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_bulk_target (
    bulk_id uuid NOT NULL,
    "position" integer NOT NULL,
    contact_id uuid NOT NULL
);


--
-- Name: contact_campaign; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_campaign (
    contact_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    sent_at timestamp with time zone NOT NULL,
    opened_at timestamp with time zone,
    clicked_at timestamp with time zone
);


--
-- Name: contact_click; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_click (
    contact_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    url character varying(2000) NOT NULL,
    clicked_at timestamp with time zone NOT NULL
);


--
-- Name: contact_export; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_export (
    id uuid NOT NULL,
    file_name character varying(255) NOT NULL,
    format character varying(4) NOT NULL,
    columns jsonb NOT NULL,
    criteria jsonb NOT NULL,
    description character varying(300) NOT NULL,
    status character varying(8) NOT NULL,
    total_rows integer,
    written_rows integer DEFAULT 0 NOT NULL,
    file_key character varying(300),
    file_size bigint,
    message character varying(500),
    owner_name character varying(200) NOT NULL,
    owner_email character varying(254),
    notify boolean NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    expires_at timestamp with time zone,
    version bigint NOT NULL,
    CONSTRAINT contact_export_format_check CHECK (((format)::text = ANY (ARRAY[('CSV'::character varying)::text, ('XLSX'::character varying)::text]))),
    CONSTRAINT contact_export_status_check CHECK (((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text, ('DONE'::character varying)::text, ('FAILED'::character varying)::text, ('EXPIRED'::character varying)::text])))
);


--
-- Name: contact_form_field; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_form_field (
    field_key character varying(20) NOT NULL,
    shown boolean NOT NULL,
    required boolean NOT NULL,
    "position" integer NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    CONSTRAINT contact_form_field_check CHECK ((shown OR (NOT required))),
    CONSTRAINT contact_form_field_field_key_check CHECK (((field_key)::text = ANY (ARRAY[('firstName'::character varying)::text, ('lastName'::character varying)::text, ('phone'::character varying)::text, ('company'::character varying)::text, ('jobTitle'::character varying)::text, ('country'::character varying)::text, ('state'::character varying)::text, ('city'::character varying)::text, ('dateOfBirth'::character varying)::text])))
);


--
-- Name: contact_group; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_group (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    description character varying(500),
    category character varying(60),
    color character varying(20) NOT NULL,
    status character varying(10) NOT NULL,
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT contact_group_status_check CHECK (((status)::text = ANY (ARRAY[('ACTIVE'::character varying)::text, ('INACTIVE'::character varying)::text])))
);


--
-- Name: contact_import; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_import (
    id uuid NOT NULL,
    file_name character varying(255) NOT NULL,
    file_key character varying(300),
    file_type character varying(4) NOT NULL,
    file_size bigint NOT NULL,
    columns jsonb NOT NULL,
    sample jsonb NOT NULL,
    status character varying(10) NOT NULL,
    mapping jsonb,
    duplicates character varying(6),
    contact_status character varying(16),
    consent_at timestamp with time zone,
    list_id uuid,
    group_id uuid,
    tag_ids jsonb DEFAULT '[]'::jsonb NOT NULL,
    plan jsonb,
    total_rows integer,
    next_row integer DEFAULT 0 NOT NULL,
    created_count integer DEFAULT 0 NOT NULL,
    updated_count integer DEFAULT 0 NOT NULL,
    skipped_count integer DEFAULT 0 NOT NULL,
    failed_count integer DEFAULT 0 NOT NULL,
    cancel_requested boolean DEFAULT false NOT NULL,
    message character varying(500),
    owner_name character varying(200) NOT NULL,
    owner_email character varying(254),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    queued_at timestamp with time zone,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    version bigint NOT NULL,
    CONSTRAINT contact_import_contact_status_check CHECK (((contact_status)::text = ANY (ARRAY[('SUBSCRIBED'::character varying)::text, ('UNSUBSCRIBED'::character varying)::text]))),
    CONSTRAINT contact_import_duplicates_check CHECK (((duplicates)::text = ANY (ARRAY[('SKIP'::character varying)::text, ('UPDATE'::character varying)::text]))),
    CONSTRAINT contact_import_file_type_check CHECK (((file_type)::text = ANY (ARRAY[('CSV'::character varying)::text, ('XLSX'::character varying)::text]))),
    CONSTRAINT contact_import_status_check CHECK (((status)::text = ANY (ARRAY[('UPLOADED'::character varying)::text, ('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text, ('DONE'::character varying)::text, ('FAILED'::character varying)::text, ('CANCELLED'::character varying)::text])))
);


--
-- Name: contact_import_error; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_import_error (
    import_id uuid NOT NULL,
    row_number integer NOT NULL,
    email character varying(254),
    message character varying(500) NOT NULL
);


--
-- Name: contact_list; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_list (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    description character varying(500),
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: contact_status_change; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_status_change (
    id uuid NOT NULL,
    contact_id uuid NOT NULL,
    from_status character varying(16),
    to_status character varying(16) NOT NULL,
    reason character varying(500) NOT NULL,
    changed_at timestamp with time zone NOT NULL,
    changed_by uuid NOT NULL,
    changed_by_name character varying(200) NOT NULL
);


--
-- Name: contact_tag; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.contact_tag (
    contact_id uuid NOT NULL,
    tag_id uuid NOT NULL,
    added_at timestamp with time zone NOT NULL,
    added_by uuid NOT NULL
);


--
-- Name: content_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.content_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT content_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: content_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.content_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: custom_field; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.custom_field (
    id uuid NOT NULL,
    field_key character varying(40) NOT NULL,
    label character varying(100) NOT NULL,
    type character varying(10) NOT NULL,
    choices jsonb DEFAULT '[]'::jsonb NOT NULL,
    required boolean DEFAULT false NOT NULL,
    "position" integer NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    shown boolean DEFAULT true NOT NULL,
    CONSTRAINT ck_custom_field_shown CHECK ((shown OR (NOT required))),
    CONSTRAINT custom_field_type_check CHECK (((type)::text = ANY (ARRAY[('TEXT'::character varying)::text, ('NUMBER'::character varying)::text, ('DATE'::character varying)::text, ('BOOLEAN'::character varying)::text, ('CHOICE'::character varying)::text])))
);


--
-- Name: delivery_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.delivery_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT delivery_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: delivery_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.delivery_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: delivery_setting; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.delivery_setting (
    id uuid NOT NULL,
    require_verified_domain boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    track_opens boolean DEFAULT true NOT NULL,
    track_clicks boolean DEFAULT true NOT NULL
);


--
-- Name: email_provider; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_provider (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    kind character varying(12) NOT NULL,
    host character varying(255) NOT NULL,
    port integer NOT NULL,
    security character varying(10) NOT NULL,
    region character varying(30),
    username character varying(320),
    password_enc text,
    per_second integer,
    per_hour integer,
    per_day integer,
    enabled boolean DEFAULT true NOT NULL,
    is_default boolean DEFAULT false NOT NULL,
    last_test_at timestamp with time zone,
    last_test_ok boolean,
    last_test_message character varying(500),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT email_provider_kind_check CHECK (((kind)::text = ANY (ARRAY[('SMTP'::character varying)::text, ('AMAZON_SES'::character varying)::text]))),
    CONSTRAINT email_provider_per_day_check CHECK ((per_day > 0)),
    CONSTRAINT email_provider_per_hour_check CHECK ((per_hour > 0)),
    CONSTRAINT email_provider_per_second_check CHECK ((per_second > 0)),
    CONSTRAINT email_provider_port_check CHECK (((port >= 1) AND (port <= 65535))),
    CONSTRAINT email_provider_security_check CHECK (((security)::text = ANY (ARRAY[('NONE'::character varying)::text, ('STARTTLS'::character varying)::text, ('SSL'::character varying)::text])))
);


--
-- Name: email_section; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_section (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    mjml text NOT NULL,
    mjml_bytes integer NOT NULL,
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: email_template; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_template (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    editor character varying(10) NOT NULL,
    project text,
    mjml text,
    html text DEFAULT ''::text NOT NULL,
    html_bytes integer DEFAULT 0 NOT NULL,
    owner_name character varying(200) NOT NULL,
    updated_by_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    category_id uuid,
    shared boolean DEFAULT false NOT NULL,
    campaign_id uuid,
    CONSTRAINT email_template_check CHECK ((((editor)::text = 'BUILDER'::text) OR (project IS NULL))),
    CONSTRAINT email_template_editor_check CHECK (((editor)::text = ANY (ARRAY[('BUILDER'::character varying)::text, ('CODE'::character varying)::text])))
);


--
-- Name: email_template_favorite; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_template_favorite (
    user_id uuid NOT NULL,
    template_id uuid NOT NULL,
    favorited_at timestamp with time zone NOT NULL
);


--
-- Name: email_template_revision; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.email_template_revision (
    id uuid NOT NULL,
    template_id uuid NOT NULL,
    number integer NOT NULL,
    project text,
    mjml text,
    html text NOT NULL,
    html_bytes integer NOT NULL,
    saved_at timestamp with time zone NOT NULL,
    saved_by uuid NOT NULL,
    saved_by_name character varying(200) NOT NULL
);


--
-- Name: engagement_campaign; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.engagement_campaign (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    sent_at timestamp with time zone NOT NULL
);


--
-- Name: flyway_history_audience; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_audience (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: flyway_history_campaign; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_campaign (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: flyway_history_content; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_content (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: flyway_history_delivery; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_delivery (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: flyway_history_identity; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_identity (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: flyway_history_platform; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.flyway_history_platform (
    installed_rank integer NOT NULL,
    version character varying(50),
    description character varying(200) NOT NULL,
    type character varying(20) NOT NULL,
    script character varying(1000) NOT NULL,
    checksum integer,
    installed_by character varying(100) NOT NULL,
    installed_on timestamp without time zone DEFAULT now() NOT NULL,
    execution_time integer NOT NULL,
    success boolean NOT NULL
);


--
-- Name: group_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.group_member (
    group_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    added_at timestamp with time zone NOT NULL,
    added_by uuid NOT NULL,
    source character varying(10) NOT NULL,
    CONSTRAINT group_member_source_check CHECK (((source)::text = ANY (ARRAY[('MANUAL'::character varying)::text, ('LIST'::character varying)::text, ('COPY'::character varying)::text, ('MOVE'::character varying)::text, ('IMPORT'::character varying)::text, ('API'::character varying)::text])))
);


--
-- Name: identity_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.identity_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT identity_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: identity_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.identity_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: identity_session; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.identity_session (
    primary_id character(36) NOT NULL,
    session_id character(36) NOT NULL,
    creation_time bigint NOT NULL,
    last_access_time bigint NOT NULL,
    max_inactive_interval integer NOT NULL,
    expiry_time bigint NOT NULL,
    principal_name character varying(100)
);


--
-- Name: identity_session_attributes; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.identity_session_attributes (
    session_primary_id character(36) NOT NULL,
    attribute_name character varying(200) NOT NULL,
    attribute_bytes bytea NOT NULL
);


--
-- Name: list_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.list_member (
    list_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    added_at timestamp with time zone NOT NULL,
    added_by uuid NOT NULL,
    source character varying(10) NOT NULL,
    CONSTRAINT list_member_source_check CHECK (((source)::text = ANY (ARRAY[('MANUAL'::character varying)::text, ('MOVE'::character varying)::text, ('IMPORT'::character varying)::text, ('FORM'::character varying)::text, ('API'::character varying)::text])))
);


--
-- Name: media_asset; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.media_asset (
    id uuid NOT NULL,
    name character varying(200) NOT NULL,
    alt_text character varying(500),
    content_type character varying(20) NOT NULL,
    file_key character varying(120) NOT NULL,
    thumb_key character varying(120),
    size_bytes bigint NOT NULL,
    width integer NOT NULL,
    height integer NOT NULL,
    animated boolean DEFAULT false NOT NULL,
    sha256 character varying(64) NOT NULL,
    resized_from uuid,
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    folder_id uuid,
    CONSTRAINT media_asset_content_type_check CHECK (((content_type)::text = ANY (ARRAY[('image/jpeg'::character varying)::text, ('image/png'::character varying)::text, ('image/gif'::character varying)::text, ('image/webp'::character varying)::text])))
);


--
-- Name: media_asset_pin; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.media_asset_pin (
    user_id uuid NOT NULL,
    asset_id uuid NOT NULL,
    pinned_at timestamp with time zone NOT NULL
);


--
-- Name: media_folder; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.media_folder (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    parent_id uuid,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT media_folder_check CHECK (((parent_id IS NULL) OR (parent_id <> id)))
);


--
-- Name: media_folder_pin; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.media_folder_pin (
    user_id uuid NOT NULL,
    folder_id uuid NOT NULL,
    pinned_at timestamp with time zone NOT NULL
);


--
-- Name: notification; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    request_id uuid NOT NULL,
    kind character varying(60) NOT NULL,
    category character varying(20) NOT NULL,
    title character varying(300) NOT NULL,
    body character varying(2000),
    link character varying(500),
    created_at timestamp with time zone NOT NULL,
    read_at timestamp with time zone
);


--
-- Name: notification_email; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification_email (
    id uuid NOT NULL,
    request_id uuid NOT NULL,
    user_id uuid NOT NULL,
    kind character varying(60) NOT NULL,
    to_address character varying(254) NOT NULL,
    to_name character varying(200),
    subject character varying(300) NOT NULL,
    body text NOT NULL,
    link character varying(1000),
    status character varying(10) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    last_error character varying(500),
    created_at timestamp with time zone NOT NULL,
    sent_at timestamp with time zone,
    CONSTRAINT notification_email_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('SENT'::character varying)::text, ('FAILED'::character varying)::text])))
);


--
-- Name: notification_preference; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notification_preference (
    user_id uuid NOT NULL,
    kind character varying(60) NOT NULL,
    in_app boolean NOT NULL,
    email boolean NOT NULL,
    updated_at timestamp with time zone NOT NULL
);


--
-- Name: oauth2_authorization; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.oauth2_authorization (
    id character varying(100) NOT NULL,
    registered_client_id character varying(100) NOT NULL,
    principal_name character varying(200) NOT NULL,
    authorization_grant_type character varying(100) NOT NULL,
    authorized_scopes character varying(1000),
    attributes text,
    state character varying(500),
    authorization_code_value text,
    authorization_code_issued_at timestamp without time zone,
    authorization_code_expires_at timestamp without time zone,
    authorization_code_metadata text,
    access_token_value text,
    access_token_issued_at timestamp without time zone,
    access_token_expires_at timestamp without time zone,
    access_token_metadata text,
    access_token_type character varying(100),
    access_token_scopes character varying(1000),
    oidc_id_token_value text,
    oidc_id_token_issued_at timestamp without time zone,
    oidc_id_token_expires_at timestamp without time zone,
    oidc_id_token_metadata text,
    refresh_token_value text,
    refresh_token_issued_at timestamp without time zone,
    refresh_token_expires_at timestamp without time zone,
    refresh_token_metadata text,
    user_code_value text,
    user_code_issued_at timestamp without time zone,
    user_code_expires_at timestamp without time zone,
    user_code_metadata text,
    device_code_value text,
    device_code_issued_at timestamp without time zone,
    device_code_expires_at timestamp without time zone,
    device_code_metadata text
);


--
-- Name: oauth2_authorization_consent; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.oauth2_authorization_consent (
    registered_client_id character varying(100) NOT NULL,
    principal_name character varying(200) NOT NULL,
    authorities character varying(1000) NOT NULL
);


--
-- Name: password_reset; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.password_reset (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    token_hash character(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    used_at timestamp with time zone,
    revoked_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: permission; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permission (
    code character varying(100) NOT NULL,
    module character varying(40) NOT NULL,
    submodule character varying(40) NOT NULL,
    action character varying(40) NOT NULL,
    name character varying(120) NOT NULL,
    description character varying(300) NOT NULL,
    own_scope boolean DEFAULT false NOT NULL,
    status character varying(10) DEFAULT 'ACTIVE'::character varying NOT NULL,
    sort_order integer NOT NULL,
    updated_at timestamp with time zone,
    updated_by uuid,
    CONSTRAINT ck_permission_status CHECK (((status)::text = ANY (ARRAY[('ACTIVE'::character varying)::text, ('INACTIVE'::character varying)::text])))
);


--
-- Name: permission_change; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.permission_change (
    id uuid NOT NULL,
    actor_id uuid NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    target_type character varying(12) NOT NULL,
    target_id character varying(100) NOT NULL,
    target_name character varying(254) NOT NULL,
    permission character varying(100),
    change character varying(20) NOT NULL,
    detail character varying(300),
    CONSTRAINT ck_permission_change_target CHECK (((target_type)::text = ANY (ARRAY[('ROLE'::character varying)::text, ('USER'::character varying)::text, ('PERMISSION'::character varying)::text])))
);


--
-- Name: platform_outbox_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.platform_outbox_event (
    id uuid NOT NULL,
    event_type character varying(150) NOT NULL,
    source character varying(60) NOT NULL,
    subject character varying(200) NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    correlation_id character varying(64),
    actor_id uuid,
    payload jsonb NOT NULL,
    status character varying(12) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    last_error character varying(1000),
    delivered_at timestamp with time zone,
    CONSTRAINT platform_outbox_event_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('PROCESSING'::character varying)::text, ('DELIVERED'::character varying)::text, ('DEAD'::character varying)::text])))
);


--
-- Name: platform_processed_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.platform_processed_event (
    handler character varying(100) NOT NULL,
    event_id uuid NOT NULL,
    processed_at timestamp with time zone NOT NULL
);


--
-- Name: reply; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reply (
    id uuid NOT NULL,
    mailbox_id uuid NOT NULL,
    uid bigint NOT NULL,
    header_id character varying(300) NOT NULL,
    message_id uuid NOT NULL,
    job_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    owner_id uuid,
    contact_id uuid NOT NULL,
    matched_by character varying(10) NOT NULL,
    from_email character varying(320) NOT NULL,
    from_name character varying(200),
    subject character varying(500),
    snippet character varying(300),
    text_body text,
    html_body text,
    attachments jsonb DEFAULT '[]'::jsonb NOT NULL,
    auto_reply boolean DEFAULT false NOT NULL,
    too_large boolean DEFAULT false NOT NULL,
    received_at timestamp with time zone NOT NULL,
    created_at timestamp with time zone NOT NULL,
    to_emails text,
    cc_emails text,
    CONSTRAINT reply_matched_by_check CHECK (((matched_by)::text = ANY (ARRAY[('HEADER'::character varying)::text, ('SUBJECT'::character varying)::text, ('ADDRESS'::character varying)::text, ('MANUAL'::character varying)::text])))
);


--
-- Name: reply_answer; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reply_answer (
    id uuid NOT NULL,
    reply_id uuid NOT NULL,
    from_email character varying(320) NOT NULL,
    from_name character varying(100),
    to_email text NOT NULL,
    subject character varying(500) NOT NULL,
    text_body text NOT NULL,
    header_id character varying(300) NOT NULL,
    provider_id uuid,
    status character varying(10) NOT NULL,
    error character varying(500),
    sent_by uuid NOT NULL,
    sent_by_name character varying(200),
    sent_at timestamp with time zone NOT NULL,
    cc_emails text,
    bcc_emails text,
    html_body text,
    CONSTRAINT reply_answer_status_check CHECK (((status)::text = ANY (ARRAY[('SENT'::character varying)::text, ('FAILED'::character varying)::text])))
);


--
-- Name: reply_read; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reply_read (
    reply_id uuid NOT NULL,
    user_id uuid NOT NULL,
    read_at timestamp with time zone NOT NULL
);


--
-- Name: role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role (
    id uuid NOT NULL,
    code character varying(60) NOT NULL,
    name character varying(120) NOT NULL,
    description character varying(500),
    system_role boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: role_permission; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.role_permission (
    role_id uuid NOT NULL,
    permission character varying(100) NOT NULL,
    scope character varying(10) DEFAULT 'ALL'::character varying NOT NULL,
    CONSTRAINT ck_role_permission_scope CHECK (((scope)::text = ANY (ARRAY[('ALL'::character varying)::text, ('OWN'::character varying)::text])))
);


--
-- Name: segment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.segment (
    id uuid NOT NULL,
    name character varying(100) NOT NULL,
    description character varying(500),
    kind character varying(10) NOT NULL,
    definition jsonb NOT NULL,
    snapshot_at timestamp with time zone,
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT segment_check CHECK ((((kind)::text = 'DYNAMIC'::text) OR (snapshot_at IS NOT NULL))),
    CONSTRAINT segment_kind_check CHECK (((kind)::text = ANY (ARRAY[('DYNAMIC'::character varying)::text, ('STATIC'::character varying)::text])))
);


--
-- Name: segment_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.segment_member (
    segment_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    added_at timestamp with time zone NOT NULL
);


--
-- Name: send_job; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.send_job (
    id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    owner_id uuid,
    campaign_name character varying(200) NOT NULL,
    subject character varying(300) NOT NULL,
    preview_text character varying(300),
    sender_id uuid,
    from_email character varying(320),
    from_name character varying(100),
    reply_to character varying(320),
    provider_id uuid,
    html text,
    html_ready boolean DEFAULT false NOT NULL,
    recipients_received integer DEFAULT 0 NOT NULL,
    recipients_total integer,
    recipients_done boolean DEFAULT false NOT NULL,
    status character varying(10) NOT NULL,
    priority integer DEFAULT 5 NOT NULL,
    failure_reason character varying(500),
    created_at timestamp with time zone NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    last_progress_at timestamp with time zone,
    locked_until timestamp with time zone,
    track_opens boolean DEFAULT false NOT NULL,
    track_clicks boolean DEFAULT false NOT NULL,
    CONSTRAINT send_job_status_check CHECK (((status)::text = ANY (ARRAY[('WAITING'::character varying)::text, ('READY'::character varying)::text, ('SENDING'::character varying)::text, ('PAUSED'::character varying)::text, ('SENT'::character varying)::text, ('FAILED'::character varying)::text, ('CANCELLED'::character varying)::text])))
);


--
-- Name: send_message; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.send_message (
    id uuid NOT NULL,
    job_id uuid NOT NULL,
    contact_id uuid NOT NULL,
    email character varying(320) NOT NULL,
    data jsonb NOT NULL,
    status character varying(10) NOT NULL,
    attempts integer DEFAULT 0 NOT NULL,
    next_attempt_at timestamp with time zone NOT NULL,
    locked_until timestamp with time zone,
    provider_id uuid,
    message_id character varying(300),
    smtp_reply character varying(500),
    last_error character varying(500),
    sent_at timestamp with time zone,
    updated_at timestamp with time zone NOT NULL,
    opened_at timestamp with time zone,
    opens integer DEFAULT 0 NOT NULL,
    clicked_at timestamp with time zone,
    clicks integer DEFAULT 0 NOT NULL,
    CONSTRAINT send_message_status_check CHECK (((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('SENDING'::character varying)::text, ('SENT'::character varying)::text, ('DEFERRED'::character varying)::text, ('FAILED'::character varying)::text, ('BOUNCED'::character varying)::text, ('COMPLAINED'::character varying)::text, ('CANCELLED'::character varying)::text])))
);


--
-- Name: sender; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sender (
    id uuid NOT NULL,
    email character varying(320) NOT NULL,
    name character varying(100) NOT NULL,
    reply_to character varying(320),
    domain_id uuid,
    is_default boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: sending_domain; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sending_domain (
    id uuid NOT NULL,
    name character varying(253) NOT NULL,
    verify_token character varying(64) NOT NULL,
    dkim_selector character varying(63) NOT NULL,
    dkim_public_key text NOT NULL,
    dkim_private_key_enc text NOT NULL,
    added_by_name character varying(200) NOT NULL,
    added_by_email character varying(320),
    status character varying(20) DEFAULT 'PENDING'::character varying NOT NULL,
    ownership_ok boolean,
    dkim_ok boolean,
    spf_ok boolean,
    dmarc_ok boolean,
    spf_found character varying(1000),
    dmarc_found character varying(1000),
    check_problem character varying(500),
    last_checked_at timestamp with time zone,
    verified_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    provider_dkim_found character varying(500),
    dkim_custom_selector character varying(63),
    provider_id uuid,
    tracking_host character varying(253),
    tracking_ok boolean,
    CONSTRAINT sending_domain_status_check CHECK (((status)::text = ANY (ARRAY[('PENDING'::character varying)::text, ('VERIFIED'::character varying)::text, ('NEEDS_ATTENTION'::character varying)::text])))
);


--
-- Name: sign_in_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.sign_in_event (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    occurred_at timestamp with time zone NOT NULL,
    outcome character varying(20) NOT NULL,
    ip character varying(45),
    user_agent character varying(300),
    CONSTRAINT ck_sign_in_event_outcome CHECK (((outcome)::text = ANY (ARRAY[('SUCCESS'::character varying)::text, ('WRONG_PASSWORD'::character varying)::text, ('LOCKED'::character varying)::text, ('DISABLED'::character varying)::text, ('SIGN_OUT'::character varying)::text])))
);


--
-- Name: suppression; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.suppression (
    email character varying(254) NOT NULL,
    reason character varying(12) NOT NULL,
    source character varying(10) NOT NULL,
    note character varying(500),
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    created_by_name character varying(200) NOT NULL,
    CONSTRAINT suppression_reason_check CHECK (((reason)::text = ANY (ARRAY[('HARD_BOUNCE'::character varying)::text, ('COMPLAINT'::character varying)::text, ('INVALID'::character varying)::text, ('MANUAL'::character varying)::text]))),
    CONSTRAINT suppression_source_check CHECK (((source)::text = ANY (ARRAY[('MANUAL'::character varying)::text, ('IMPORT'::character varying)::text, ('CONTACT'::character varying)::text, ('BULK'::character varying)::text, ('BOUNCE'::character varying)::text, ('COMPLAINT'::character varying)::text, ('API'::character varying)::text])))
);


--
-- Name: suppression_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.suppression_event (
    id uuid NOT NULL,
    email character varying(254) NOT NULL,
    action character varying(6) NOT NULL,
    reason character varying(12),
    source character varying(10),
    note character varying(500),
    occurred_at timestamp with time zone NOT NULL,
    actor_id uuid NOT NULL,
    actor_name character varying(200) NOT NULL,
    CONSTRAINT suppression_event_action_check CHECK (((action)::text = ANY (ARRAY[('ADDED'::character varying)::text, ('LIFTED'::character varying)::text]))),
    CONSTRAINT suppression_event_reason_check CHECK (((reason)::text = ANY (ARRAY[('HARD_BOUNCE'::character varying)::text, ('COMPLAINT'::character varying)::text, ('INVALID'::character varying)::text, ('MANUAL'::character varying)::text])))
);


--
-- Name: suppression_import; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.suppression_import (
    id uuid NOT NULL,
    file_name character varying(255) NOT NULL,
    file_key character varying(300),
    file_type character varying(4) NOT NULL,
    file_size bigint NOT NULL,
    reason character varying(12) NOT NULL,
    note character varying(500),
    status character varying(9) NOT NULL,
    rows_read integer DEFAULT 0 NOT NULL,
    added_count integer DEFAULT 0 NOT NULL,
    already_count integer DEFAULT 0 NOT NULL,
    invalid_count integer DEFAULT 0 NOT NULL,
    invalid_sample jsonb DEFAULT '[]'::jsonb NOT NULL,
    message character varying(500),
    actor jsonb NOT NULL,
    owner_name character varying(200) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT suppression_import_file_type_check CHECK (((file_type)::text = ANY (ARRAY[('CSV'::character varying)::text, ('XLSX'::character varying)::text]))),
    CONSTRAINT suppression_import_reason_check CHECK (((reason)::text = ANY (ARRAY[('HARD_BOUNCE'::character varying)::text, ('COMPLAINT'::character varying)::text, ('INVALID'::character varying)::text, ('MANUAL'::character varying)::text]))),
    CONSTRAINT suppression_import_status_check CHECK (((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text, ('DONE'::character varying)::text, ('FAILED'::character varying)::text])))
);


--
-- Name: tag; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.tag (
    id uuid NOT NULL,
    name character varying(50) NOT NULL,
    color character varying(20) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: template_category; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.template_category (
    id uuid NOT NULL,
    name character varying(60) NOT NULL,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone
);


--
-- Name: test_email; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.test_email (
    id uuid NOT NULL,
    sent_by uuid NOT NULL,
    sent_at timestamp with time zone NOT NULL,
    provider_id uuid,
    recipients character varying(2000) NOT NULL,
    subject character varying(300) NOT NULL,
    ok boolean NOT NULL,
    error character varying(500),
    sender_id uuid
);


--
-- Name: track_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.track_event (
    id uuid NOT NULL,
    kind character varying(10) NOT NULL,
    message_id uuid NOT NULL,
    job_id uuid NOT NULL,
    campaign_id uuid NOT NULL,
    contact_id uuid,
    link_idx integer,
    url text,
    machine boolean NOT NULL,
    device character varying(20),
    os character varying(40),
    browser character varying(40),
    country character varying(2),
    city character varying(100),
    occurred_at timestamp with time zone NOT NULL,
    CONSTRAINT track_event_kind_check CHECK (((kind)::text = ANY (ARRAY[('OPEN'::character varying)::text, ('CLICK'::character varying)::text])))
);


--
-- Name: track_link; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.track_link (
    job_id uuid NOT NULL,
    idx integer NOT NULL,
    url text NOT NULL
);


--
-- Name: user_account; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_account (
    id uuid NOT NULL,
    email character varying(254) NOT NULL,
    name character varying(200) NOT NULL,
    password_hash character varying(100),
    status character varying(12) NOT NULL,
    must_change_password boolean DEFAULT false NOT NULL,
    password_changed_at timestamp with time zone,
    failed_attempts integer DEFAULT 0 NOT NULL,
    locked_until timestamp with time zone,
    last_login_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT ck_user_account_status CHECK (((status)::text = ANY (ARRAY[('INVITED'::character varying)::text, ('ACTIVE'::character varying)::text, ('DISABLED'::character varying)::text])))
);


--
-- Name: user_invitation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_invitation (
    id uuid NOT NULL,
    user_id uuid NOT NULL,
    token_hash character(64) NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    accepted_at timestamp with time zone,
    revoked_at timestamp with time zone,
    created_at timestamp with time zone NOT NULL,
    created_by uuid NOT NULL,
    updated_at timestamp with time zone NOT NULL,
    updated_by uuid NOT NULL,
    version bigint NOT NULL,
    deleted_at timestamp with time zone,
    expiry_notified_at timestamp with time zone
);


--
-- Name: user_permission; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_permission (
    user_id uuid NOT NULL,
    permission character varying(100) NOT NULL,
    effect character varying(5) NOT NULL,
    scope character varying(10) DEFAULT 'ALL'::character varying NOT NULL,
    granted_by uuid NOT NULL,
    granted_at timestamp with time zone NOT NULL,
    CONSTRAINT ck_user_permission_effect CHECK (((effect)::text = ANY (ARRAY[('GRANT'::character varying)::text, ('DENY'::character varying)::text]))),
    CONSTRAINT ck_user_permission_scope CHECK (((scope)::text = ANY (ARRAY[('ALL'::character varying)::text, ('OWN'::character varying)::text])))
);


--
-- Name: user_preference; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_preference (
    user_id uuid NOT NULL,
    time_zone character varying(64),
    language character varying(10),
    date_format character varying(12),
    time_format character varying(3),
    updated_at timestamp with time zone NOT NULL,
    version bigint DEFAULT 0 NOT NULL,
    CONSTRAINT ck_user_preference_date_format CHECK (((date_format)::text = ANY (ARRAY[('DD_MM_YYYY'::character varying)::text, ('MM_DD_YYYY'::character varying)::text, ('YYYY_MM_DD'::character varying)::text, ('DD_MMM_YYYY'::character varying)::text]))),
    CONSTRAINT ck_user_preference_time_format CHECK (((time_format)::text = ANY (ARRAY[('H24'::character varying)::text, ('H12'::character varying)::text])))
);


--
-- Name: user_role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.user_role (
    user_id uuid NOT NULL,
    role_id uuid NOT NULL
);


--
-- Data for Name: access_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: audience_activity; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: audience_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: audience_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: audit_entry; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: bounce_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: bounce_mailbox; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: campaign; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: campaign_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: campaign_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: campaign_unsubscribe; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: company_email; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: company_email_copy; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: company_settings; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_bulk_action; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_bulk_target; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_campaign; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_click; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_export; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_form_field; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.contact_form_field VALUES ('firstName', true, true, 1, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('lastName', true, false, 2, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('phone', true, false, 3, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('company', true, false, 4, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('jobTitle', true, false, 5, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('country', true, false, 6, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('state', true, false, 7, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('city', true, false, 8, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');
INSERT INTO public.contact_form_field VALUES ('dateOfBirth', true, false, 9, '2026-12-20 20:10:19.821688+05:30', '00000000-0000-0000-0000-000000000001');


--
-- Data for Name: contact_group; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_import; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_import_error; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_list; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_status_change; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: contact_tag; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: content_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: content_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: custom_field; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: delivery_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: delivery_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: delivery_setting; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: email_provider; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: email_section; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: email_template; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: email_template_favorite; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: email_template_revision; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: engagement_campaign; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: flyway_history_audience; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_audience VALUES (1, '0', '<< Flyway Baseline >>', 'BASELINE', '<< Flyway Baseline >>', NULL, 'mailpilot', '2026-12-20 20:10:15.919655', 0, true);
INSERT INTO public.flyway_history_audience VALUES (2, '1', 'outbox', 'SQL', 'V1__outbox.sql', -1363937917, 'mailpilot', '2026-12-20 20:10:16.96148', 59, true);
INSERT INTO public.flyway_history_audience VALUES (3, '2', 'contacts', 'SQL', 'V2__contacts.sql', -739779683, 'mailpilot', '2026-12-20 20:10:17.348161', 566, true);
INSERT INTO public.flyway_history_audience VALUES (4, '3', 'lists', 'SQL', 'V3__lists.sql', -2025046894, 'mailpilot', '2026-12-20 20:10:18.252064', 33, true);
INSERT INTO public.flyway_history_audience VALUES (5, '4', 'groups', 'SQL', 'V4__groups.sql', -655570815, 'mailpilot', '2026-12-20 20:10:18.321895', 37, true);
INSERT INTO public.flyway_history_audience VALUES (6, '5', 'imports', 'SQL', 'V5__imports.sql', 1452470583, 'mailpilot', '2026-12-20 20:10:18.491237', 311, true);
INSERT INTO public.flyway_history_audience VALUES (7, '6', 'exports', 'SQL', 'V6__exports.sql', 1164899350, 'mailpilot', '2026-12-20 20:10:19.178626', 220, true);
INSERT INTO public.flyway_history_audience VALUES (8, '7', 'contact form', 'SQL', 'V7__contact_form.sql', 183184433, 'mailpilot', '2026-12-20 20:10:19.62629', 457, true);
INSERT INTO public.flyway_history_audience VALUES (9, '8', 'bulk actions', 'SQL', 'V8__bulk_actions.sql', 1211687613, 'mailpilot', '2026-12-20 20:10:20.283995', 70, true);
INSERT INTO public.flyway_history_audience VALUES (10, '9', 'suppression', 'SQL', 'V9__suppression.sql', 2023205955, 'mailpilot', '2026-12-20 20:10:20.399939', 90, true);
INSERT INTO public.flyway_history_audience VALUES (11, '10', 'segments', 'SQL', 'V10__segments.sql', 32573379, 'mailpilot', '2026-12-20 20:10:20.503775', 34, true);
INSERT INTO public.flyway_history_audience VALUES (12, '11', 'reports', 'SQL', 'V11__reports.sql', 1003386969, 'mailpilot', '2026-12-20 20:10:20.555546', 25, true);
INSERT INTO public.flyway_history_audience VALUES (13, '12', 'engagement', 'SQL', 'V12__engagement.sql', 521983246, 'mailpilot', '2026-12-20 20:10:20.600312', 148, true);
INSERT INTO public.flyway_history_audience VALUES (14, '13', 'per user names', 'SQL', 'V13__per_user_names.sql', -689883724, 'mailpilot', '2026-12-20 20:10:20.785302', 22, true);
INSERT INTO public.flyway_history_audience VALUES (15, '14', 'contact email per owner', 'SQL', 'V14__contact_email_per_owner.sql', -2136817851, 'mailpilot', '2026-12-20 20:10:20.840015', 31, true);


--
-- Data for Name: flyway_history_campaign; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_campaign VALUES (1, '0', '<< Flyway Baseline >>', 'BASELINE', '<< Flyway Baseline >>', NULL, 'mailpilot', '2026-12-20 20:11:58.137205', 0, true);
INSERT INTO public.flyway_history_campaign VALUES (2, '1', 'outbox', 'SQL', 'V1__outbox.sql', -344242470, 'mailpilot', '2026-12-20 20:11:58.421712', 47, true);
INSERT INTO public.flyway_history_campaign VALUES (3, '2', 'campaigns', 'SQL', 'V2__campaigns.sql', 1674696095, 'mailpilot', '2026-12-20 20:11:58.689018', 43, true);
INSERT INTO public.flyway_history_campaign VALUES (4, '3', 'sending', 'SQL', 'V3__sending.sql', 256948449, 'mailpilot', '2026-12-20 20:11:58.803977', 7, true);
INSERT INTO public.flyway_history_campaign VALUES (5, '4', 'scheduling', 'SQL', 'V4__scheduling.sql', -1373508527, 'mailpilot', '2026-12-20 20:11:58.877815', 8, true);
INSERT INTO public.flyway_history_campaign VALUES (6, '5', 'tracking', 'SQL', 'V5__tracking.sql', 1081075012, 'mailpilot', '2026-12-20 20:11:58.926287', 7, true);


--
-- Data for Name: flyway_history_content; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_content VALUES (1, '0', '<< Flyway Baseline >>', 'BASELINE', '<< Flyway Baseline >>', NULL, 'mailpilot', '2026-12-20 20:11:12.163681', 0, true);
INSERT INTO public.flyway_history_content VALUES (2, '1', 'outbox', 'SQL', 'V1__outbox.sql', 1690675424, 'mailpilot', '2026-12-20 20:11:12.447676', 37, true);
INSERT INTO public.flyway_history_content VALUES (3, '2', 'media', 'SQL', 'V2__media.sql', -1787169746, 'mailpilot', '2026-12-20 20:11:12.682297', 63, true);
INSERT INTO public.flyway_history_content VALUES (4, '3', 'media folders', 'SQL', 'V3__media_folders.sql', 1534482228, 'mailpilot', '2026-12-20 20:11:12.832702', 33, true);
INSERT INTO public.flyway_history_content VALUES (5, '4', 'email templates', 'SQL', 'V4__email_templates.sql', 794961920, 'mailpilot', '2026-12-20 20:11:12.891541', 45, true);
INSERT INTO public.flyway_history_content VALUES (6, '5', 'email sections', 'SQL', 'V5__email_sections.sql', 960665934, 'mailpilot', '2026-12-20 20:11:12.958276', 17, true);
INSERT INTO public.flyway_history_content VALUES (7, '6', 'template categories', 'SQL', 'V6__template_categories.sql', -1412935875, 'mailpilot', '2026-12-20 20:11:12.987642', 25, true);
INSERT INTO public.flyway_history_content VALUES (8, '7', 'campaign emails', 'SQL', 'V7__campaign_emails.sql', 96453842, 'mailpilot', '2026-12-20 20:11:13.032801', 7, true);
INSERT INTO public.flyway_history_content VALUES (9, '8', 'per user folder names', 'SQL', 'V8__per_user_folder_names.sql', 1056386986, 'mailpilot', '2026-12-20 20:11:13.062482', 11, true);
INSERT INTO public.flyway_history_content VALUES (10, '9', 'templates private', 'SQL', 'V9__templates_private.sql', 1567295031, 'mailpilot', '2026-12-20 20:11:13.08876', 15, true);


--
-- Data for Name: flyway_history_delivery; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_delivery VALUES (1, '0', '<< Flyway Baseline >>', 'BASELINE', '<< Flyway Baseline >>', NULL, 'mailpilot', '2026-12-20 20:12:39.362864', 0, true);
INSERT INTO public.flyway_history_delivery VALUES (2, '1', 'outbox', 'SQL', 'V1__outbox.sql', 1357758081, 'mailpilot', '2026-12-20 20:12:39.592307', 38, true);
INSERT INTO public.flyway_history_delivery VALUES (3, '2', 'email providers', 'SQL', 'V2__email_providers.sql', 509181765, 'mailpilot', '2026-12-20 20:12:39.777465', 51, true);
INSERT INTO public.flyway_history_delivery VALUES (4, '3', 'domains and senders', 'SQL', 'V3__domains_and_senders.sql', 29707600, 'mailpilot', '2026-12-20 20:12:39.883776', 36, true);
INSERT INTO public.flyway_history_delivery VALUES (5, '4', 'sending rules', 'SQL', 'V4__sending_rules.sql', 300674252, 'mailpilot', '2026-12-20 20:12:39.946974', 14, true);
INSERT INTO public.flyway_history_delivery VALUES (6, '5', 'sending', 'SQL', 'V5__sending.sql', -884298169, 'mailpilot', '2026-12-20 20:12:39.989499', 33, true);
INSERT INTO public.flyway_history_delivery VALUES (7, '6', 'send control', 'SQL', 'V6__send_control.sql', 1221370463, 'mailpilot', '2026-12-20 20:12:40.049429', 12, true);
INSERT INTO public.flyway_history_delivery VALUES (8, '7', 'inbox readiness', 'SQL', 'V7__inbox_readiness.sql', 948068518, 'mailpilot', '2026-12-20 20:12:40.100755', 4, true);
INSERT INTO public.flyway_history_delivery VALUES (9, '8', 'domain provider', 'SQL', 'V8__domain_provider.sql', -1104292864, 'mailpilot', '2026-12-20 20:12:40.129271', 7, true);
INSERT INTO public.flyway_history_delivery VALUES (10, '9', 'bounces', 'SQL', 'V9__bounces.sql', -1363509763, 'mailpilot', '2026-12-20 20:12:40.149668', 47, true);
INSERT INTO public.flyway_history_delivery VALUES (11, '10', 'tracking', 'SQL', 'V10__tracking.sql', -752324470, 'mailpilot', '2026-12-20 20:12:40.244055', 61, true);
INSERT INTO public.flyway_history_delivery VALUES (12, '11', 'reports', 'SQL', 'V11__reports.sql', -300969446, 'mailpilot', '2026-12-20 20:12:40.371685', 17, true);
INSERT INTO public.flyway_history_delivery VALUES (13, '12', 'replies', 'SQL', 'V12__replies.sql', 527436811, 'mailpilot', '2026-12-20 20:12:40.404205', 25, true);
INSERT INTO public.flyway_history_delivery VALUES (14, '13', 'mailbox microsoft', 'SQL', 'V13__mailbox_microsoft.sql', -1118229102, 'mailpilot', '2026-12-20 20:12:40.454244', 10, true);
INSERT INTO public.flyway_history_delivery VALUES (15, '14', 'reply reads answers', 'SQL', 'V14__reply_reads_answers.sql', 625892650, 'mailpilot', '2026-12-20 20:12:40.47752', 48, true);
INSERT INTO public.flyway_history_delivery VALUES (16, '15', 'reply answer copies', 'SQL', 'V15__reply_answer_copies.sql', -2091077154, 'mailpilot', '2026-12-20 20:12:40.544151', 9, true);
INSERT INTO public.flyway_history_delivery VALUES (17, '16', 'mailbox graph', 'SQL', 'V16__mailbox_graph.sql', -1263001033, 'mailpilot', '2026-12-21 14:46:20.899418', 103, true);
INSERT INTO public.flyway_history_delivery VALUES (18, '17', 'reply recipients', 'SQL', 'V17__reply_recipients.sql', 954986339, 'mailpilot', '2026-12-21 15:20:31.219447', 41, true);


--
-- Data for Name: flyway_history_identity; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_identity VALUES (1, '1', 'outbox', 'SQL', 'V1__outbox.sql', 725940319, 'mailpilot', '2026-12-20 20:09:26.419143', 40, true);
INSERT INTO public.flyway_history_identity VALUES (2, '2', 'accounts and roles', 'SQL', 'V2__accounts_and_roles.sql', -2133111120, 'mailpilot', '2026-12-20 20:09:26.51405', 51, true);
INSERT INTO public.flyway_history_identity VALUES (3, '3', 'oauth2 authorization', 'SQL', 'V3__oauth2_authorization.sql', 2061066759, 'mailpilot', '2026-12-20 20:09:26.594029', 22, true);
INSERT INTO public.flyway_history_identity VALUES (4, '4', 'invitations and resets', 'SQL', 'V4__invitations_and_resets.sql', -1743979879, 'mailpilot', '2026-12-20 20:09:26.62927', 29, true);
INSERT INTO public.flyway_history_identity VALUES (5, '5', 'sign in event', 'SQL', 'V5__sign_in_event.sql', 349412345, 'mailpilot', '2026-12-20 20:09:26.679336', 22, true);
INSERT INTO public.flyway_history_identity VALUES (6, '6', 'sessions', 'SQL', 'V6__sessions.sql', 1293603091, 'mailpilot', '2026-12-20 20:09:26.71321', 30, true);
INSERT INTO public.flyway_history_identity VALUES (7, '7', 'access control', 'SQL', 'V7__access_control.sql', 1721348974, 'mailpilot', '2026-12-20 20:09:26.756131', 42, true);
INSERT INTO public.flyway_history_identity VALUES (8, '8', 'invitation expiry notice', 'SQL', 'V8__invitation_expiry_notice.sql', -2082411740, 'mailpilot', '2026-12-20 20:09:26.815216', 7, true);
INSERT INTO public.flyway_history_identity VALUES (9, '9', 'company email', 'SQL', 'V9__company_email.sql', 2128656529, 'mailpilot', '2026-12-20 20:09:26.830544', 8, true);


--
-- Data for Name: flyway_history_platform; Type: TABLE DATA; Schema: public; Owner: -
--

INSERT INTO public.flyway_history_platform VALUES (1, '0', '<< Flyway Baseline >>', 'BASELINE', '<< Flyway Baseline >>', NULL, 'mailpilot', '2026-12-20 20:09:47.613904', 0, true);
INSERT INTO public.flyway_history_platform VALUES (2, '1', 'outbox', 'SQL', 'V1__outbox.sql', 1023863298, 'mailpilot', '2026-12-20 20:09:47.723619', 38, true);
INSERT INTO public.flyway_history_platform VALUES (3, '2', 'settings', 'SQL', 'V2__settings.sql', -2006773133, 'mailpilot', '2026-12-20 20:09:47.811821', 38, true);
INSERT INTO public.flyway_history_platform VALUES (4, '3', 'audit log', 'SQL', 'V3__audit_log.sql', -26019796, 'mailpilot', '2026-12-20 20:09:47.87979', 599, true);
INSERT INTO public.flyway_history_platform VALUES (5, '4', 'notifications', 'SQL', 'V4__notifications.sql', 1956072273, 'mailpilot', '2026-12-20 20:09:48.498012', 35, true);
INSERT INTO public.flyway_history_platform VALUES (6, '5', 'company email', 'SQL', 'V5__company_email.sql', -1204859243, 'mailpilot', '2026-12-20 20:09:48.556187', 13, true);


--
-- Data for Name: group_member; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: identity_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: identity_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: identity_session; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: identity_session_attributes; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: list_member; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: media_asset; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: media_asset_pin; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: media_folder; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: media_folder_pin; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: notification; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: notification_email; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: notification_preference; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: oauth2_authorization; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: oauth2_authorization_consent; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: password_reset; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: permission; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: permission_change; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: platform_outbox_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: platform_processed_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: reply; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: reply_answer; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: reply_read; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: role; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: role_permission; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: segment; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: segment_member; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: send_job; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: send_message; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: sender; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: sending_domain; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: sign_in_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: suppression; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: suppression_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: suppression_import; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: tag; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: template_category; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: test_email; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: track_event; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: track_link; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: user_account; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: user_invitation; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: user_permission; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: user_preference; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Data for Name: user_role; Type: TABLE DATA; Schema: public; Owner: -
--



--
-- Name: access_event access_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.access_event
    ADD CONSTRAINT access_event_pkey PRIMARY KEY (id);


--
-- Name: audience_activity audience_activity_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audience_activity
    ADD CONSTRAINT audience_activity_pkey PRIMARY KEY (id);


--
-- Name: audience_outbox_event audience_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audience_outbox_event
    ADD CONSTRAINT audience_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: audience_processed_event audience_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audience_processed_event
    ADD CONSTRAINT audience_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: audit_entry audit_entry_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.audit_entry
    ADD CONSTRAINT audit_entry_pkey PRIMARY KEY (id);


--
-- Name: bounce_event bounce_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bounce_event
    ADD CONSTRAINT bounce_event_pkey PRIMARY KEY (id);


--
-- Name: bounce_event bounce_event_source_ref_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bounce_event
    ADD CONSTRAINT bounce_event_source_ref_key UNIQUE (source_ref);


--
-- Name: bounce_mailbox bounce_mailbox_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bounce_mailbox
    ADD CONSTRAINT bounce_mailbox_pkey PRIMARY KEY (id);


--
-- Name: campaign_outbox_event campaign_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.campaign_outbox_event
    ADD CONSTRAINT campaign_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: campaign campaign_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.campaign
    ADD CONSTRAINT campaign_pkey PRIMARY KEY (id);


--
-- Name: campaign_processed_event campaign_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.campaign_processed_event
    ADD CONSTRAINT campaign_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: campaign_unsubscribe campaign_unsubscribe_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.campaign_unsubscribe
    ADD CONSTRAINT campaign_unsubscribe_pkey PRIMARY KEY (campaign_id, contact_id);


--
-- Name: company_email_copy company_email_copy_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.company_email_copy
    ADD CONSTRAINT company_email_copy_pkey PRIMARY KEY (id);


--
-- Name: company_email company_email_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.company_email
    ADD CONSTRAINT company_email_pkey PRIMARY KEY (id);


--
-- Name: company_settings company_settings_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.company_settings
    ADD CONSTRAINT company_settings_pkey PRIMARY KEY (id);


--
-- Name: contact_bulk_action contact_bulk_action_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_bulk_action
    ADD CONSTRAINT contact_bulk_action_pkey PRIMARY KEY (id);


--
-- Name: contact_bulk_target contact_bulk_target_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_bulk_target
    ADD CONSTRAINT contact_bulk_target_pkey PRIMARY KEY (bulk_id, "position");


--
-- Name: contact_campaign contact_campaign_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_campaign
    ADD CONSTRAINT contact_campaign_pkey PRIMARY KEY (contact_id, campaign_id);


--
-- Name: contact_click contact_click_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_click
    ADD CONSTRAINT contact_click_pkey PRIMARY KEY (contact_id, campaign_id, url);


--
-- Name: contact_export contact_export_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_export
    ADD CONSTRAINT contact_export_pkey PRIMARY KEY (id);


--
-- Name: contact_form_field contact_form_field_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_form_field
    ADD CONSTRAINT contact_form_field_pkey PRIMARY KEY (field_key);


--
-- Name: contact_group contact_group_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_group
    ADD CONSTRAINT contact_group_pkey PRIMARY KEY (id);


--
-- Name: contact_import_error contact_import_error_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_import_error
    ADD CONSTRAINT contact_import_error_pkey PRIMARY KEY (import_id, row_number);


--
-- Name: contact_import contact_import_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_import
    ADD CONSTRAINT contact_import_pkey PRIMARY KEY (id);


--
-- Name: contact_list contact_list_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_list
    ADD CONSTRAINT contact_list_pkey PRIMARY KEY (id);


--
-- Name: contact contact_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact
    ADD CONSTRAINT contact_pkey PRIMARY KEY (id);


--
-- Name: contact_status_change contact_status_change_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_status_change
    ADD CONSTRAINT contact_status_change_pkey PRIMARY KEY (id);


--
-- Name: contact_tag contact_tag_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_tag
    ADD CONSTRAINT contact_tag_pkey PRIMARY KEY (contact_id, tag_id);


--
-- Name: content_outbox_event content_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.content_outbox_event
    ADD CONSTRAINT content_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: content_processed_event content_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.content_processed_event
    ADD CONSTRAINT content_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: custom_field custom_field_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.custom_field
    ADD CONSTRAINT custom_field_pkey PRIMARY KEY (id);


--
-- Name: delivery_outbox_event delivery_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.delivery_outbox_event
    ADD CONSTRAINT delivery_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: delivery_processed_event delivery_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.delivery_processed_event
    ADD CONSTRAINT delivery_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: delivery_setting delivery_setting_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.delivery_setting
    ADD CONSTRAINT delivery_setting_pkey PRIMARY KEY (id);


--
-- Name: email_provider email_provider_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_provider
    ADD CONSTRAINT email_provider_pkey PRIMARY KEY (id);


--
-- Name: email_section email_section_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_section
    ADD CONSTRAINT email_section_pkey PRIMARY KEY (id);


--
-- Name: email_template_favorite email_template_favorite_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template_favorite
    ADD CONSTRAINT email_template_favorite_pkey PRIMARY KEY (user_id, template_id);


--
-- Name: email_template email_template_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template
    ADD CONSTRAINT email_template_pkey PRIMARY KEY (id);


--
-- Name: email_template_revision email_template_revision_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template_revision
    ADD CONSTRAINT email_template_revision_pkey PRIMARY KEY (id);


--
-- Name: email_template_revision email_template_revision_template_id_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template_revision
    ADD CONSTRAINT email_template_revision_template_id_number_key UNIQUE (template_id, number);


--
-- Name: engagement_campaign engagement_campaign_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.engagement_campaign
    ADD CONSTRAINT engagement_campaign_pkey PRIMARY KEY (id);


--
-- Name: flyway_history_audience flyway_history_audience_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_audience
    ADD CONSTRAINT flyway_history_audience_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_history_campaign flyway_history_campaign_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_campaign
    ADD CONSTRAINT flyway_history_campaign_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_history_content flyway_history_content_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_content
    ADD CONSTRAINT flyway_history_content_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_history_delivery flyway_history_delivery_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_delivery
    ADD CONSTRAINT flyway_history_delivery_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_history_identity flyway_history_identity_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_identity
    ADD CONSTRAINT flyway_history_identity_pk PRIMARY KEY (installed_rank);


--
-- Name: flyway_history_platform flyway_history_platform_pk; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.flyway_history_platform
    ADD CONSTRAINT flyway_history_platform_pk PRIMARY KEY (installed_rank);


--
-- Name: group_member group_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.group_member
    ADD CONSTRAINT group_member_pkey PRIMARY KEY (group_id, contact_id);


--
-- Name: identity_outbox_event identity_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.identity_outbox_event
    ADD CONSTRAINT identity_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: identity_processed_event identity_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.identity_processed_event
    ADD CONSTRAINT identity_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: identity_session_attributes identity_session_attributes_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.identity_session_attributes
    ADD CONSTRAINT identity_session_attributes_pkey PRIMARY KEY (session_primary_id, attribute_name);


--
-- Name: identity_session identity_session_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.identity_session
    ADD CONSTRAINT identity_session_pkey PRIMARY KEY (primary_id);


--
-- Name: list_member list_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.list_member
    ADD CONSTRAINT list_member_pkey PRIMARY KEY (list_id, contact_id);


--
-- Name: media_asset_pin media_asset_pin_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_asset_pin
    ADD CONSTRAINT media_asset_pin_pkey PRIMARY KEY (user_id, asset_id);


--
-- Name: media_asset media_asset_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_asset
    ADD CONSTRAINT media_asset_pkey PRIMARY KEY (id);


--
-- Name: media_folder_pin media_folder_pin_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_folder_pin
    ADD CONSTRAINT media_folder_pin_pkey PRIMARY KEY (user_id, folder_id);


--
-- Name: media_folder media_folder_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_folder
    ADD CONSTRAINT media_folder_pkey PRIMARY KEY (id);


--
-- Name: notification_email notification_email_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_email
    ADD CONSTRAINT notification_email_pkey PRIMARY KEY (id);


--
-- Name: notification notification_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification
    ADD CONSTRAINT notification_pkey PRIMARY KEY (id);


--
-- Name: notification_preference notification_preference_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_preference
    ADD CONSTRAINT notification_preference_pkey PRIMARY KEY (user_id, kind);


--
-- Name: oauth2_authorization_consent oauth2_authorization_consent_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.oauth2_authorization_consent
    ADD CONSTRAINT oauth2_authorization_consent_pkey PRIMARY KEY (registered_client_id, principal_name);


--
-- Name: oauth2_authorization oauth2_authorization_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.oauth2_authorization
    ADD CONSTRAINT oauth2_authorization_pkey PRIMARY KEY (id);


--
-- Name: password_reset password_reset_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_reset
    ADD CONSTRAINT password_reset_pkey PRIMARY KEY (id);


--
-- Name: permission_change permission_change_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission_change
    ADD CONSTRAINT permission_change_pkey PRIMARY KEY (id);


--
-- Name: permission permission_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.permission
    ADD CONSTRAINT permission_pkey PRIMARY KEY (code);


--
-- Name: platform_outbox_event platform_outbox_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.platform_outbox_event
    ADD CONSTRAINT platform_outbox_event_pkey PRIMARY KEY (id);


--
-- Name: platform_processed_event platform_processed_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.platform_processed_event
    ADD CONSTRAINT platform_processed_event_pkey PRIMARY KEY (handler, event_id);


--
-- Name: reply_answer reply_answer_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply_answer
    ADD CONSTRAINT reply_answer_pkey PRIMARY KEY (id);


--
-- Name: reply reply_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply
    ADD CONSTRAINT reply_pkey PRIMARY KEY (id);


--
-- Name: reply_read reply_read_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply_read
    ADD CONSTRAINT reply_read_pkey PRIMARY KEY (reply_id, user_id);


--
-- Name: role_permission role_permission_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permission
    ADD CONSTRAINT role_permission_pkey PRIMARY KEY (role_id, permission);


--
-- Name: role role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (id);


--
-- Name: segment_member segment_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.segment_member
    ADD CONSTRAINT segment_member_pkey PRIMARY KEY (segment_id, contact_id);


--
-- Name: segment segment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.segment
    ADD CONSTRAINT segment_pkey PRIMARY KEY (id);


--
-- Name: send_job send_job_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.send_job
    ADD CONSTRAINT send_job_pkey PRIMARY KEY (id);


--
-- Name: send_message send_message_job_id_contact_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.send_message
    ADD CONSTRAINT send_message_job_id_contact_id_key UNIQUE (job_id, contact_id);


--
-- Name: send_message send_message_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.send_message
    ADD CONSTRAINT send_message_pkey PRIMARY KEY (id);


--
-- Name: sender sender_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sender
    ADD CONSTRAINT sender_pkey PRIMARY KEY (id);


--
-- Name: sending_domain sending_domain_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sending_domain
    ADD CONSTRAINT sending_domain_pkey PRIMARY KEY (id);


--
-- Name: sign_in_event sign_in_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sign_in_event
    ADD CONSTRAINT sign_in_event_pkey PRIMARY KEY (id);


--
-- Name: suppression_event suppression_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.suppression_event
    ADD CONSTRAINT suppression_event_pkey PRIMARY KEY (id);


--
-- Name: suppression_import suppression_import_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.suppression_import
    ADD CONSTRAINT suppression_import_pkey PRIMARY KEY (id);


--
-- Name: suppression suppression_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.suppression
    ADD CONSTRAINT suppression_pkey PRIMARY KEY (email);


--
-- Name: tag tag_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.tag
    ADD CONSTRAINT tag_pkey PRIMARY KEY (id);


--
-- Name: template_category template_category_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.template_category
    ADD CONSTRAINT template_category_pkey PRIMARY KEY (id);


--
-- Name: test_email test_email_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.test_email
    ADD CONSTRAINT test_email_pkey PRIMARY KEY (id);


--
-- Name: track_event track_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.track_event
    ADD CONSTRAINT track_event_pkey PRIMARY KEY (id);


--
-- Name: track_link track_link_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.track_link
    ADD CONSTRAINT track_link_pkey PRIMARY KEY (job_id, idx);


--
-- Name: user_account user_account_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_account
    ADD CONSTRAINT user_account_pkey PRIMARY KEY (id);


--
-- Name: user_invitation user_invitation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitation
    ADD CONSTRAINT user_invitation_pkey PRIMARY KEY (id);


--
-- Name: user_permission user_permission_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_permission
    ADD CONSTRAINT user_permission_pkey PRIMARY KEY (user_id, permission);


--
-- Name: user_preference user_preference_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_preference
    ADD CONSTRAINT user_preference_pkey PRIMARY KEY (user_id);


--
-- Name: user_role user_role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_pkey PRIMARY KEY (user_id, role_id);


--
-- Name: notification_email ux_notification_email_request_user; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification_email
    ADD CONSTRAINT ux_notification_email_request_user UNIQUE (request_id, user_id);


--
-- Name: notification ux_notification_request_user; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notification
    ADD CONSTRAINT ux_notification_request_user UNIQUE (request_id, user_id);


--
-- Name: password_reset ux_password_reset_token; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_reset
    ADD CONSTRAINT ux_password_reset_token UNIQUE (token_hash);


--
-- Name: user_invitation ux_user_invitation_token; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitation
    ADD CONSTRAINT ux_user_invitation_token UNIQUE (token_hash);


--
-- Name: flyway_history_audience_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_audience_s_idx ON public.flyway_history_audience USING btree (success);


--
-- Name: flyway_history_campaign_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_campaign_s_idx ON public.flyway_history_campaign USING btree (success);


--
-- Name: flyway_history_content_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_content_s_idx ON public.flyway_history_content USING btree (success);


--
-- Name: flyway_history_delivery_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_delivery_s_idx ON public.flyway_history_delivery USING btree (success);


--
-- Name: flyway_history_identity_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_identity_s_idx ON public.flyway_history_identity USING btree (success);


--
-- Name: flyway_history_platform_s_idx; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX flyway_history_platform_s_idx ON public.flyway_history_platform USING btree (success);


--
-- Name: ix_access_event_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_access_event_time ON public.access_event USING btree (occurred_at DESC);


--
-- Name: ix_access_event_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_access_event_user ON public.access_event USING btree (user_id, occurred_at DESC);


--
-- Name: ix_audience_activity_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audience_activity_email ON public.audience_activity USING btree (occurred_at, subject_id) WHERE (((subject_type)::text = 'CONTACT'::text) AND ((type)::text = ANY (ARRAY[('EMAIL_OPENED'::character varying)::text, ('EMAIL_CLICKED'::character varying)::text])));


--
-- Name: ix_audience_activity_recent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audience_activity_recent ON public.audience_activity USING btree (occurred_at DESC, id DESC) WHERE (((subject_type)::text = 'CONTACT'::text) AND ((type)::text = ANY (ARRAY[('CREATED'::character varying)::text, ('STATUS_CHANGED'::character varying)::text, ('EMAIL_OPENED'::character varying)::text, ('EMAIL_CLICKED'::character varying)::text])));


--
-- Name: ix_audience_activity_subject; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audience_activity_subject ON public.audience_activity USING btree (subject_type, subject_id, id DESC);


--
-- Name: ix_audience_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audience_outbox_due ON public.audience_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_audience_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audience_outbox_type ON public.audience_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_audit_entry_actor; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audit_entry_actor ON public.audit_entry USING btree (actor_id, occurred_at DESC);


--
-- Name: ix_audit_entry_record; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audit_entry_record ON public.audit_entry USING btree (entity_type, entity_id, occurred_at DESC);


--
-- Name: ix_audit_entry_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_audit_entry_time ON public.audit_entry USING btree (occurred_at DESC, id DESC);


--
-- Name: ix_bounce_event_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_bounce_event_campaign ON public.bounce_event USING btree (campaign_id);


--
-- Name: ix_bounce_event_domain; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_bounce_event_domain ON public.bounce_event USING btree (from_domain, occurred_at DESC);


--
-- Name: ix_bounce_event_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_bounce_event_email ON public.bounce_event USING btree (email, occurred_at DESC);


--
-- Name: ix_bounce_event_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_bounce_event_time ON public.bounce_event USING btree (occurred_at DESC);


--
-- Name: ix_campaign_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_due ON public.campaign USING btree (scheduled_at) WHERE ((status)::text = 'SCHEDULED'::text);


--
-- Name: ix_campaign_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_outbox_due ON public.campaign_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_campaign_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_outbox_type ON public.campaign_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_campaign_owner; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_owner ON public.campaign USING btree (created_by);


--
-- Name: ix_campaign_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_status ON public.campaign USING btree (status);


--
-- Name: ix_campaign_unsubscribe_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_unsubscribe_time ON public.campaign_unsubscribe USING btree (occurred_at);


--
-- Name: ix_campaign_updated; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_campaign_updated ON public.campaign USING btree (updated_at DESC, id DESC);


--
-- Name: ix_contact_bulk_action_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_bulk_action_created ON public.contact_bulk_action USING btree (created_by, created_at DESC);


--
-- Name: ix_contact_bulk_action_queued; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_bulk_action_queued ON public.contact_bulk_action USING btree (created_at) WHERE ((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text]));


--
-- Name: ix_contact_campaign_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_campaign_campaign ON public.contact_campaign USING btree (campaign_id);


--
-- Name: ix_contact_campaign_sent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_campaign_sent ON public.contact_campaign USING btree (contact_id, sent_at DESC);


--
-- Name: ix_contact_country; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_country ON public.contact USING btree (country) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_created ON public.contact USING btree (created_at DESC, id DESC) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_created_all; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_created_all ON public.contact USING btree (created_at);


--
-- Name: ix_contact_custom; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_custom ON public.contact USING gin (custom jsonb_path_ops);


--
-- Name: ix_contact_deleted; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_deleted ON public.contact USING btree (deleted_at) WHERE (deleted_at IS NOT NULL);


--
-- Name: ix_contact_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_email ON public.contact USING btree (lower((email)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_export_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_export_created ON public.contact_export USING btree (created_by, created_at DESC);


--
-- Name: ix_contact_export_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_export_expiry ON public.contact_export USING btree (expires_at) WHERE (file_key IS NOT NULL);


--
-- Name: ix_contact_export_queued; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_export_queued ON public.contact_export USING btree (created_at) WHERE ((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text]));


--
-- Name: ix_contact_group_category; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_group_category ON public.contact_group USING btree (lower((category)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_group_deleted; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_group_deleted ON public.contact_group USING btree (deleted_at) WHERE (deleted_at IS NOT NULL);


--
-- Name: ix_contact_import_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_import_created ON public.contact_import USING btree (created_by, created_at DESC);


--
-- Name: ix_contact_import_queued; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_import_queued ON public.contact_import USING btree (queued_at) WHERE ((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text]));


--
-- Name: ix_contact_list_deleted; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_list_deleted ON public.contact_list USING btree (deleted_at) WHERE (deleted_at IS NOT NULL);


--
-- Name: ix_contact_owner; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_owner ON public.contact USING btree (created_by) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_search; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_search ON public.contact USING gin (search_text public.gin_trgm_ops);


--
-- Name: ix_contact_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_status ON public.contact USING btree (status) WHERE (deleted_at IS NULL);


--
-- Name: ix_contact_status_change; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_status_change ON public.contact_status_change USING btree (contact_id, changed_at DESC);


--
-- Name: ix_contact_status_change_to; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_status_change_to ON public.contact_status_change USING btree (to_status, changed_at);


--
-- Name: ix_contact_tag_tag; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_contact_tag_tag ON public.contact_tag USING btree (tag_id);


--
-- Name: ix_content_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_content_outbox_due ON public.content_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_content_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_content_outbox_type ON public.content_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_delivery_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_delivery_outbox_due ON public.delivery_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_delivery_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_delivery_outbox_type ON public.delivery_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_email_section_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_section_name ON public.email_section USING btree (lower((name)::text), id);


--
-- Name: ix_email_template_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_template_campaign ON public.email_template USING btree (campaign_id) WHERE (campaign_id IS NOT NULL);


--
-- Name: ix_email_template_category; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_template_category ON public.email_template USING btree (category_id);


--
-- Name: ix_email_template_favorite_template; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_template_favorite_template ON public.email_template_favorite USING btree (template_id);


--
-- Name: ix_email_template_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_template_name ON public.email_template USING gin (lower((name)::text) public.gin_trgm_ops);


--
-- Name: ix_email_template_updated; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_email_template_updated ON public.email_template USING btree (updated_at DESC, id DESC);


--
-- Name: ix_engagement_campaign_sent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_engagement_campaign_sent ON public.engagement_campaign USING btree (sent_at DESC);


--
-- Name: ix_group_member_contact; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_group_member_contact ON public.group_member USING btree (contact_id);


--
-- Name: ix_identity_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_identity_outbox_due ON public.identity_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_identity_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_identity_outbox_type ON public.identity_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_identity_session_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_identity_session_expiry ON public.identity_session USING btree (expiry_time);


--
-- Name: ix_identity_session_principal; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_identity_session_principal ON public.identity_session USING btree (principal_name);


--
-- Name: ix_list_member_contact; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_list_member_contact ON public.list_member USING btree (contact_id);


--
-- Name: ix_media_asset_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_asset_created ON public.media_asset USING btree (created_at DESC, id DESC) WHERE (deleted_at IS NULL);


--
-- Name: ix_media_asset_deleted; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_asset_deleted ON public.media_asset USING btree (deleted_at) WHERE (deleted_at IS NOT NULL);


--
-- Name: ix_media_asset_folder; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_asset_folder ON public.media_asset USING btree (folder_id, created_at DESC, id DESC) WHERE (deleted_at IS NULL);


--
-- Name: ix_media_asset_name; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_asset_name ON public.media_asset USING gin (lower((name)::text) public.gin_trgm_ops);


--
-- Name: ix_media_asset_pin_asset; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_asset_pin_asset ON public.media_asset_pin USING btree (asset_id);


--
-- Name: ix_media_folder_parent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_media_folder_parent ON public.media_folder USING btree (parent_id);


--
-- Name: ix_notification_email_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_notification_email_due ON public.notification_email USING btree (next_attempt_at) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: ix_notification_unread; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_notification_unread ON public.notification USING btree (user_id, id DESC) WHERE (read_at IS NULL);


--
-- Name: ix_notification_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_notification_user ON public.notification USING btree (user_id, id DESC);


--
-- Name: ix_oauth2_authorization_principal; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_oauth2_authorization_principal ON public.oauth2_authorization USING btree (principal_name);


--
-- Name: ix_password_reset_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_password_reset_user ON public.password_reset USING btree (user_id, created_at);


--
-- Name: ix_permission_change_target; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_permission_change_target ON public.permission_change USING btree (target_type, target_id, occurred_at DESC);


--
-- Name: ix_permission_change_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_permission_change_time ON public.permission_change USING btree (occurred_at DESC);


--
-- Name: ix_platform_outbox_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_platform_outbox_due ON public.platform_outbox_event USING btree (status, next_attempt_at);


--
-- Name: ix_platform_outbox_type; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_platform_outbox_type ON public.platform_outbox_event USING btree (event_type, occurred_at);


--
-- Name: ix_reply_answer_reply; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_reply_answer_reply ON public.reply_answer USING btree (reply_id, sent_at);


--
-- Name: ix_reply_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_reply_campaign ON public.reply USING btree (campaign_id, received_at DESC);


--
-- Name: ix_reply_owner; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_reply_owner ON public.reply USING btree (owner_id, received_at DESC);


--
-- Name: ix_reply_received; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_reply_received ON public.reply USING btree (received_at DESC, id DESC);


--
-- Name: ix_segment_member_contact; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_segment_member_contact ON public.segment_member USING btree (contact_id);


--
-- Name: ix_send_job_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_job_campaign ON public.send_job USING btree (campaign_id, created_at DESC);


--
-- Name: ix_send_job_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_job_due ON public.send_job USING btree (status, priority DESC, created_at);


--
-- Name: ix_send_job_started; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_job_started ON public.send_job USING btree (COALESCE(started_at, created_at));


--
-- Name: ix_send_message_due; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_message_due ON public.send_message USING btree (job_id, status, next_attempt_at);


--
-- Name: ix_send_message_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_message_email ON public.send_message USING btree (lower((email)::text), sent_at DESC);


--
-- Name: ix_send_message_sent; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_message_sent ON public.send_message USING btree (provider_id, sent_at) WHERE (sent_at IS NOT NULL);


--
-- Name: ix_send_message_sent_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_send_message_sent_at ON public.send_message USING btree (sent_at) WHERE (sent_at IS NOT NULL);


--
-- Name: ix_sender_domain; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_sender_domain ON public.sender USING btree (domain_id);


--
-- Name: ix_sending_domain_provider; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_sending_domain_provider ON public.sending_domain USING btree (provider_id) WHERE (provider_id IS NOT NULL);


--
-- Name: ix_sign_in_event_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_sign_in_event_time ON public.sign_in_event USING btree (occurred_at);


--
-- Name: ix_sign_in_event_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_sign_in_event_user ON public.sign_in_event USING btree (user_id, occurred_at DESC);


--
-- Name: ix_suppression_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_suppression_created ON public.suppression USING btree (created_at DESC);


--
-- Name: ix_suppression_email_trgm; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_suppression_email_trgm ON public.suppression USING gin (email public.gin_trgm_ops);


--
-- Name: ix_suppression_event_email; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_suppression_event_email ON public.suppression_event USING btree (email, occurred_at DESC);


--
-- Name: ix_suppression_import_created; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_suppression_import_created ON public.suppression_import USING btree (created_by, created_at DESC);


--
-- Name: ix_suppression_import_queued; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_suppression_import_queued ON public.suppression_import USING btree (created_at) WHERE ((status)::text = 'QUEUED'::text);


--
-- Name: ix_test_email_sender; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_test_email_sender ON public.test_email USING btree (sent_by, sent_at DESC);


--
-- Name: ix_track_event_campaign; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_track_event_campaign ON public.track_event USING btree (campaign_id, occurred_at);


--
-- Name: ix_track_event_contact; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_track_event_contact ON public.track_event USING btree (contact_id, occurred_at DESC);


--
-- Name: ix_track_event_job; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_track_event_job ON public.track_event USING btree (job_id, kind, link_idx);


--
-- Name: ix_track_event_message; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_track_event_message ON public.track_event USING btree (message_id);


--
-- Name: ix_track_event_time; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_track_event_time ON public.track_event USING btree (occurred_at) WHERE (NOT machine);


--
-- Name: ix_user_invitation_unnotified_expiry; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_user_invitation_unnotified_expiry ON public.user_invitation USING btree (expires_at) WHERE ((accepted_at IS NULL) AND (revoked_at IS NULL) AND (expiry_notified_at IS NULL));


--
-- Name: ix_user_invitation_user; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_user_invitation_user ON public.user_invitation USING btree (user_id);


--
-- Name: ix_user_role_role; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX ix_user_role_role ON public.user_role USING btree (role_id);


--
-- Name: ux_bounce_mailbox_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_bounce_mailbox_name ON public.bounce_mailbox USING btree (lower((name)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ux_contact_bulk_action_one_open; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_contact_bulk_action_one_open ON public.contact_bulk_action USING btree (created_by) WHERE ((status)::text = ANY (ARRAY[('QUEUED'::character varying)::text, ('RUNNING'::character varying)::text]));


--
-- Name: ux_contact_email; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_contact_email ON public.contact USING btree (created_by, lower((email)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ux_contact_group_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_contact_group_name ON public.contact_group USING btree (created_by, lower((name)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ux_contact_list_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_contact_list_name ON public.contact_list USING btree (created_by, lower((name)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ux_custom_field_key; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_custom_field_key ON public.custom_field USING btree (field_key);


--
-- Name: ux_custom_field_label; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_custom_field_label ON public.custom_field USING btree (lower((label)::text));


--
-- Name: ux_email_provider_default; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_email_provider_default ON public.email_provider USING btree (is_default) WHERE is_default;


--
-- Name: ux_email_provider_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_email_provider_name ON public.email_provider USING btree (lower((name)::text));


--
-- Name: ux_identity_session_id; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_identity_session_id ON public.identity_session USING btree (session_id);


--
-- Name: ux_media_folder_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_media_folder_name ON public.media_folder USING btree (created_by, COALESCE(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), lower((name)::text));


--
-- Name: ux_reply_header; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_reply_header ON public.reply USING btree (mailbox_id, header_id);


--
-- Name: ux_role_code; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_role_code ON public.role USING btree (code) WHERE (deleted_at IS NULL);


--
-- Name: ux_role_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_role_name ON public.role USING btree (lower((name)::text)) WHERE (deleted_at IS NULL);


--
-- Name: ux_segment_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_segment_name ON public.segment USING btree (created_by, lower((name)::text));


--
-- Name: ux_sender_default; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_sender_default ON public.sender USING btree (is_default) WHERE is_default;


--
-- Name: ux_sender_email; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_sender_email ON public.sender USING btree (lower((email)::text));


--
-- Name: ux_sending_domain_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_sending_domain_name ON public.sending_domain USING btree (name);


--
-- Name: ux_tag_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_tag_name ON public.tag USING btree (lower((name)::text));


--
-- Name: ux_template_category_name; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_template_category_name ON public.template_category USING btree (lower((name)::text));


--
-- Name: ux_user_account_email; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX ux_user_account_email ON public.user_account USING btree (lower((email)::text)) WHERE (deleted_at IS NULL);


--
-- Name: audit_entry audit_entry_protect; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER audit_entry_protect BEFORE DELETE OR UPDATE ON public.audit_entry FOR EACH ROW EXECUTE FUNCTION public.audit_entry_protect();


--
-- Name: bounce_event bounce_event_message_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.bounce_event
    ADD CONSTRAINT bounce_event_message_id_fkey FOREIGN KEY (message_id) REFERENCES public.send_message(id) ON DELETE SET NULL;


--
-- Name: contact_bulk_target contact_bulk_target_bulk_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_bulk_target
    ADD CONSTRAINT contact_bulk_target_bulk_id_fkey FOREIGN KEY (bulk_id) REFERENCES public.contact_bulk_action(id) ON DELETE CASCADE;


--
-- Name: contact_campaign contact_campaign_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_campaign
    ADD CONSTRAINT contact_campaign_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: contact_click contact_click_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_click
    ADD CONSTRAINT contact_click_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: contact_import_error contact_import_error_import_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_import_error
    ADD CONSTRAINT contact_import_error_import_id_fkey FOREIGN KEY (import_id) REFERENCES public.contact_import(id) ON DELETE CASCADE;


--
-- Name: contact_status_change contact_status_change_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_status_change
    ADD CONSTRAINT contact_status_change_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: contact_tag contact_tag_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_tag
    ADD CONSTRAINT contact_tag_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: contact_tag contact_tag_tag_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.contact_tag
    ADD CONSTRAINT contact_tag_tag_id_fkey FOREIGN KEY (tag_id) REFERENCES public.tag(id) ON DELETE CASCADE;


--
-- Name: email_template email_template_category_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template
    ADD CONSTRAINT email_template_category_id_fkey FOREIGN KEY (category_id) REFERENCES public.template_category(id) ON DELETE SET NULL;


--
-- Name: email_template_favorite email_template_favorite_template_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template_favorite
    ADD CONSTRAINT email_template_favorite_template_id_fkey FOREIGN KEY (template_id) REFERENCES public.email_template(id) ON DELETE CASCADE;


--
-- Name: email_template_revision email_template_revision_template_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.email_template_revision
    ADD CONSTRAINT email_template_revision_template_id_fkey FOREIGN KEY (template_id) REFERENCES public.email_template(id) ON DELETE CASCADE;


--
-- Name: group_member group_member_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.group_member
    ADD CONSTRAINT group_member_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: group_member group_member_group_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.group_member
    ADD CONSTRAINT group_member_group_id_fkey FOREIGN KEY (group_id) REFERENCES public.contact_group(id) ON DELETE CASCADE;


--
-- Name: identity_session_attributes identity_session_attributes_session_primary_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.identity_session_attributes
    ADD CONSTRAINT identity_session_attributes_session_primary_id_fkey FOREIGN KEY (session_primary_id) REFERENCES public.identity_session(primary_id) ON DELETE CASCADE;


--
-- Name: list_member list_member_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.list_member
    ADD CONSTRAINT list_member_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: list_member list_member_list_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.list_member
    ADD CONSTRAINT list_member_list_id_fkey FOREIGN KEY (list_id) REFERENCES public.contact_list(id) ON DELETE CASCADE;


--
-- Name: media_asset media_asset_folder_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_asset
    ADD CONSTRAINT media_asset_folder_id_fkey FOREIGN KEY (folder_id) REFERENCES public.media_folder(id) ON DELETE SET NULL;


--
-- Name: media_asset_pin media_asset_pin_asset_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_asset_pin
    ADD CONSTRAINT media_asset_pin_asset_id_fkey FOREIGN KEY (asset_id) REFERENCES public.media_asset(id) ON DELETE CASCADE;


--
-- Name: media_asset media_asset_resized_from_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_asset
    ADD CONSTRAINT media_asset_resized_from_fkey FOREIGN KEY (resized_from) REFERENCES public.media_asset(id) ON DELETE SET NULL;


--
-- Name: media_folder media_folder_parent_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_folder
    ADD CONSTRAINT media_folder_parent_id_fkey FOREIGN KEY (parent_id) REFERENCES public.media_folder(id);


--
-- Name: media_folder_pin media_folder_pin_folder_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.media_folder_pin
    ADD CONSTRAINT media_folder_pin_folder_id_fkey FOREIGN KEY (folder_id) REFERENCES public.media_folder(id) ON DELETE CASCADE;


--
-- Name: password_reset password_reset_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.password_reset
    ADD CONSTRAINT password_reset_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.user_account(id) ON DELETE CASCADE;


--
-- Name: reply_answer reply_answer_reply_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply_answer
    ADD CONSTRAINT reply_answer_reply_id_fkey FOREIGN KEY (reply_id) REFERENCES public.reply(id) ON DELETE CASCADE;


--
-- Name: reply reply_mailbox_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply
    ADD CONSTRAINT reply_mailbox_id_fkey FOREIGN KEY (mailbox_id) REFERENCES public.bounce_mailbox(id) ON DELETE CASCADE;


--
-- Name: reply reply_message_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply
    ADD CONSTRAINT reply_message_id_fkey FOREIGN KEY (message_id) REFERENCES public.send_message(id) ON DELETE CASCADE;


--
-- Name: reply_read reply_read_reply_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reply_read
    ADD CONSTRAINT reply_read_reply_id_fkey FOREIGN KEY (reply_id) REFERENCES public.reply(id) ON DELETE CASCADE;


--
-- Name: role_permission role_permission_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.role_permission
    ADD CONSTRAINT role_permission_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.role(id) ON DELETE CASCADE;


--
-- Name: segment_member segment_member_contact_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.segment_member
    ADD CONSTRAINT segment_member_contact_id_fkey FOREIGN KEY (contact_id) REFERENCES public.contact(id) ON DELETE CASCADE;


--
-- Name: segment_member segment_member_segment_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.segment_member
    ADD CONSTRAINT segment_member_segment_id_fkey FOREIGN KEY (segment_id) REFERENCES public.segment(id) ON DELETE CASCADE;


--
-- Name: send_job send_job_provider_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.send_job
    ADD CONSTRAINT send_job_provider_id_fkey FOREIGN KEY (provider_id) REFERENCES public.email_provider(id) ON DELETE SET NULL;


--
-- Name: send_message send_message_job_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.send_message
    ADD CONSTRAINT send_message_job_id_fkey FOREIGN KEY (job_id) REFERENCES public.send_job(id) ON DELETE CASCADE;


--
-- Name: sender sender_domain_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sender
    ADD CONSTRAINT sender_domain_id_fkey FOREIGN KEY (domain_id) REFERENCES public.sending_domain(id);


--
-- Name: sending_domain sending_domain_provider_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sending_domain
    ADD CONSTRAINT sending_domain_provider_id_fkey FOREIGN KEY (provider_id) REFERENCES public.email_provider(id) ON DELETE SET NULL;


--
-- Name: sign_in_event sign_in_event_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.sign_in_event
    ADD CONSTRAINT sign_in_event_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.user_account(id) ON DELETE CASCADE;


--
-- Name: test_email test_email_provider_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.test_email
    ADD CONSTRAINT test_email_provider_id_fkey FOREIGN KEY (provider_id) REFERENCES public.email_provider(id) ON DELETE SET NULL;


--
-- Name: test_email test_email_sender_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.test_email
    ADD CONSTRAINT test_email_sender_id_fkey FOREIGN KEY (sender_id) REFERENCES public.sender(id) ON DELETE SET NULL;


--
-- Name: track_event track_event_message_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.track_event
    ADD CONSTRAINT track_event_message_id_fkey FOREIGN KEY (message_id) REFERENCES public.send_message(id) ON DELETE CASCADE;


--
-- Name: track_link track_link_job_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.track_link
    ADD CONSTRAINT track_link_job_id_fkey FOREIGN KEY (job_id) REFERENCES public.send_job(id) ON DELETE CASCADE;


--
-- Name: user_invitation user_invitation_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_invitation
    ADD CONSTRAINT user_invitation_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.user_account(id) ON DELETE CASCADE;


--
-- Name: user_permission user_permission_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_permission
    ADD CONSTRAINT user_permission_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.user_account(id) ON DELETE CASCADE;


--
-- Name: user_role user_role_role_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_role_id_fkey FOREIGN KEY (role_id) REFERENCES public.role(id);


--
-- Name: user_role user_role_user_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.user_role
    ADD CONSTRAINT user_role_user_id_fkey FOREIGN KEY (user_id) REFERENCES public.user_account(id) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--

COMMIT;
