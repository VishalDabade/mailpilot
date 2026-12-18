# Database: tables and owners

MailPilot uses **one PostgreSQL 17 database, `mailpilot`, with one schema**. Every table belongs to
exactly one service. Only the owner reads or writes it; other services ask through the API or react
to events (coding standards 6.1). This file is the list of owners: add a line in the same change
that adds a migration.

## Rules

- Infrastructure tables that every service has carry the service prefix from
  `mailpilot.service-prefix`: `<prefix>_outbox_event`, `<prefix>_processed_event`,
  `<prefix>_scheduled_task`, and the Flyway history `flyway_history_<prefix>`.
- Business tables use plain names that are unique across MailPilot (`contact`, `campaign`,
  `app_user`). Check this list before choosing a name.
- Each service has its own migration folder `db/migration/<prefix>` and its own Flyway history
  table; `baseline-on-migrate` lets a service migrate after others already created tables.
- Ids are `uuid` (UUIDv7, made by the application), times are `timestamptz` in UTC, JSON is `jsonb`.

## Tables

| Table | Owner | Since | Purpose |
|---|---|---|---|
| `flyway_history_identity` | identity-service | F-01 | Flyway migration history |
| `identity_outbox_event` | identity-service | F-01 | Events waiting to be delivered (transactional outbox) |
| `identity_processed_event` | identity-service | F-01 | Events each handler already processed (idempotency) |
| `user_account` | identity-service | F-02 | People who use MailPilot: email (unique, case-insensitive), BCrypt hash, status INVITED/ACTIVE/DISABLED, lockout counters |
| `role` | identity-service | F-02 | Roles; the five default roles have `system_role = true` |
| `role_permission` | identity-service | F-02 | Permission code and scope ALL/OWN granted by each role |
| `user_role` | identity-service | F-02 | Roles held by each user |
| `user_invitation` | identity-service | F-02 | Invitation links: SHA-256 hash of the token, expiry, accepted/revoked time; `expiry_notified_at` (F-06) records when the inviter was told it ran out unused |
| `password_reset` | identity-service | F-02 | Password reset links: SHA-256 hash of the token, expiry, use time |
| `sign_in_event` | identity-service | F-02 | Sign-ins, failed attempts and sign-outs, with IP and browser; kept 180 days |
| `oauth2_authorization`, `oauth2_authorization_consent` | identity-service | F-02 | Spring Authorization Server tables (`text` in place of `blob`); the web client is configured in code, not stored |
| `identity_session`, `identity_session_attributes` | identity-service | F-02 | Browser sessions of the sign-in server (Spring Session JDBC) |
| `permission` | identity-service | F-03 | The permission catalog, kept in step with the code at every start; administrators switch permissions on and off |
| `user_permission` | identity-service | F-03 | Single-user exceptions: GRANT (with scope) or DENY of one permission |
| `access_event` | identity-service | F-03 | Refused API requests (401 and 403) of identity-service; kept 180 days |
| `permission_change` | identity-service | F-03 | Who changed which role, user access or permission status, and when; kept |
| `company_email_copy` | identity-service | F-04 | One row: the company's email settings as platform-service last sent them (`platform.company-email.changed.v1`; a newer version wins); invitations, password resets and password-changed notices go through them when switched on. The password stays encrypted |
| `flyway_history_platform` | platform-service | F-04 | Flyway migration history |
| `platform_outbox_event` | platform-service | F-04 | Events waiting to be delivered (transactional outbox) |
| `platform_processed_event` | platform-service | F-04 | Events each handler already processed (idempotency) |
| `company_settings` | platform-service | F-04 | One row: company name, website, industry, address, display defaults (time zone, language, date and time format) and the logo's storage key (the file is on local disk) |
| `user_preference` | platform-service | F-04 | Each person's own time zone, language, date and time format; an empty column follows the company default |
| `company_email` | platform-service | F-04 | One row: the company's own email settings (Company Settings, Email configuration): switched on or off, From address and name, reply-to, SMTP server, port, security, user name, the password encrypted with `MASTER_KEY` (never returned), and the last test email's time, result and message |
| `audit_entry` | platform-service | F-05 | The audit log: who changed which record, when, in which service, and the changed fields before and after (sensitive values as `***`). One row per audit event id, so a repeated delivery is stored once. A trigger refuses every update, and deletes of rows younger than a year; the nightly job removes rows past the retention (730 days) |
| `notification` | platform-service | F-06 | In-app notifications: recipient, kind, category, title and text (filled in when received), link inside the app, read time. One row per request and person, so a repeated delivery is stored once. Read rows are removed after 90 days, unread after a year |
| `notification_preference` | platform-service | F-06 | A person's own choice per kind (in the app, by email); no row means the kind's default. Security notices cannot be switched off |
| `notification_email` | platform-service | F-06 | Notification emails waiting to go out or sent: status `PENDING`/`SENT`/`FAILED`, attempts (at most 8, waiting 1, 2, 4… minutes), last error. Finished rows are removed after 90 days |
| `audience_outbox_event` | audience-service | Audience 1 | Events waiting to be delivered (transactional outbox) |
| `audience_processed_event` | audience-service | Audience 1 | Events each handler already processed (idempotency) |
| `contact` | audience-service | Audience 1 | One recipient: email (one live contact per address, case ignored), first and last name, phone, company, job title, country, state, city, date of birth, status (`SUBSCRIBED`, `UNSUBSCRIBED`, `PENDING`, `BOUNCED`, `COMPLAINED`, `SUPPRESSED`), source, consent time, custom field values (`custom`, jsonb), owner (creator and their name), a search column kept by the database (trigram index). Soft delete: restorable for 30 days, then removed for good by a nightly job. Only live `SUBSCRIBED` contacts receive email (Audience 7: the recipient count reads `list_member`, `group_member` and `contact`, no table of its own) |
| `contact_status_change` | audience-service | Audience 1 | Every status change of a contact: from, to, reason, when, by whom |
| `custom_field` | audience-service | Audience 1 | Admin-defined contact attributes: key (fixed), label, type (text, number, date, yes/no, choice), choices, required, shown on the contact form, order (shared with `contact_form_field`). At most 100; a hidden field is never required |
| `contact_form_field` | audience-service | Contact form | How each built-in contact attribute (first name, last name, phone, company, job title, country, state, city, date of birth) appears on the Add / Edit contact form: shown, required, order. Email has no row: always shown and required. Defaults: all shown, only first name required. Required fields are checked on create, edit and import (new contacts) |
| `tag` | audience-service | Audience 1 | Labels with a colour; names unique, case ignored |
| `contact_tag` | audience-service | Audience 1 | Which contacts have which tags, added when and by whom |
| `audience_activity` | audience-service | Audience 1 | The timeline of contacts, lists, groups and (since A-06) segments: what happened, when, by whom, with details. Append-only |
| `contact_list` | audience-service | Audience 2 | Lists of contacts: name (one live list per name, case ignored), description, owner (creator and their name). Soft delete: restorable for 30 days, then removed for good with its members by a nightly job; contacts stay |
| `list_member` | audience-service | Audience 2 | Which contacts are on which lists, added when, by whom and how (`MANUAL`, `MOVE`, `IMPORT`, `FORM`, `API`). Goes with its contact or list when either is removed for good |
| `contact_group` | audience-service | Audience 3 | Groups of contacts: name (one live group per name, case ignored), description, category (free text, one spelling per category), colour, status (`ACTIVE`, `INACTIVE`: inactive groups are not offered for campaigns), owner. Soft delete: restorable for 30 days, then removed for good with its members by a nightly job; contacts stay |
| `group_member` | audience-service | Audience 3 | Which contacts are in which groups, added when, by whom and how (`MANUAL`, `LIST`, `COPY`, `MOVE`, `IMPORT`, `API`). Goes with its contact or group when either is removed for good |
| `contact_import` | audience-service | Audience 4 | One import of a contact file: file name and stored file key (local storage, removed when the run ends), columns and first rows, the column-to-field mapping and choices (duplicates SKIP/UPDATE, status of new contacts, list, group, tags), status (`UPLOADED`, `QUEUED`, `RUNNING`, `DONE`, `FAILED`, `CANCELLED`), progress (`next_row`, counts) so a restart carries on. Uploads never started are removed after a day |
| `contact_import_error` | audience-service | Audience 4 | Rejected rows of an import (row number, address, problem), at most 10,000 per import, for the downloadable report. Goes with its import |
| `contact_export` | audience-service | Audience 5 | One export of contacts: which contacts (the contact list's filters and search, or chosen ids, and the exporter's scope), columns, format (`CSV`, `XLSX`), status (`QUEUED`, `RUNNING`, `DONE`, `FAILED`, `EXPIRED`), rows written, and the file key in local storage. Files are removed after 7 days (the row stays, `EXPIRED`) |
| `contact_bulk_action` | audience-service | Audience 6 | One bulk action on contacts: type (status, add or remove tags, set a field, owner, delete, add to / take off / move between lists and groups), its checked parameters, a description and which contacts (filters or chosen), status (`QUEUED`, `RUNNING`, `DONE`, `FAILED`, `CANCELLED`), total, next position, changed and skipped counts, cancel flag, the person who started it (to run as them in the background) and whether to notify. A unique partial index allows one open (queued or running) action per person |
| `contact_bulk_target` | audience-service | Audience 6 | The contacts of one bulk action, numbered, fixed when it starts; batches of 1,000 run in order. Removed when the action ends |
| `suppression` | audience-service | A-02 | One address that never gets marketing email, kept in lower case (primary key): reason (`HARD_BOUNCE`, `COMPLAINT`, `INVALID`, `MANUAL`), how it was added (`MANUAL`, `IMPORT`, `CONTACT`, `BULK`, `BOUNCE`, `COMPLAINT`, `API`), note, when and by whom. Contacts with the address get the matching status (Bounced, Complained, Suppressed); a lift deletes the row and makes them Unsubscribed |
| `suppression_event` | audience-service | A-02 | History of the list: every address added (`ADDED`, with reason and source) or lifted (`LIFTED`, with the reason given), when and by whom; kept after a lift |
| `suppression_import` | audience-service | A-02 | A file of addresses to suppress (.csv or .xlsx in local storage until read): reason and note for the file, status (`QUEUED`, `RUNNING`, `DONE`, `FAILED`), rows read, added, already on the list, not valid (with the first 20 rows), who started it |
| `segment` | audience-service | A-06 | Saved rules that pick contacts: name (unique, case ignored), description, kind (`DYNAMIC`, `STATIC`), the rules as JSON (match ALL or ANY of its conditions, groups nested up to 3 levels), when a static segment's snapshot was taken, owner. Deleted for good |
| `segment_member` | audience-service | A-06 | The contacts of a static segment as of its snapshot; replaced when it is refreshed or its rules change; removed with the segment or the contact |
| `flyway_history_content` | content-service | C-01 | Flyway migration history |
| `content_outbox_event` | content-service | C-01 | Events waiting to be delivered (transactional outbox) |
| `content_processed_event` | content-service | C-01 | Events each handler already processed (idempotency) |
| `media_asset` | content-service | C-01 | Images for emails: name, alt text, type (JPEG, PNG, GIF, WebP), size, width and height, animated, SHA-256, the stored file and thumbnail (paths under the local storage folder, `content/`), which image a resized copy was made from, the folder it is in (none when null; kept when deleted, so a restored image goes back there), owner. Soft-deleted: a deleted image still loads in sent emails and can be restored for 30 days, then the row and its files are removed for good |
| `media_folder` | content-service | C-01 part 2 | Folders of the media library, up to 3 levels: name (unique within the parent folder, case ignored), parent. Deleting one moves its images and folders up a level, then removes it for good |
| `media_folder_pin` | content-service | C-01 part 2 | Folders each person pinned for themselves (at most 20); removed with the folder |
| `media_asset_pin` | content-service | C-01 part 2 | Images each person pinned for themselves (at most 100); removed with the image |
| `email_template` | content-service | C-02, C-03 | Email templates: name, kind (drag-and-drop builder or own HTML), the builder project (GrapesJS JSON, builder only) and its MJML, the compiled HTML and its size, owner and last editor; C-03: its category (at most one) and whether it is shared with the team or kept to its maker.; D-03: the campaign it belongs to (a campaign's own email, kept out of the template list). Deleted for good (with its versions) |
| `email_template_revision` | content-service | C-02 | Saved versions of a template (numbered per template; project, MJML, HTML, who saved it and when). Kept every 10 minutes of editing, on Save and exit and before a restore; only the last 30 are kept |
| `email_section` | content-service | C-02 part 2 | Reusable sections: a row (one `mj-section` as MJML, at most 200 KB) saved to add to other emails; name, owner. Shared by everyone, at most 200. Emails take a copy, so changing or deleting one never changes them. Deleted for good |
| `template_category` | content-service | C-03 | Template categories: one flat list shared by everyone (name, at most 60 characters, unique ignoring case; at most 50). Deleted for good; its templates keep going, without a category |
| `email_template_favorite` | content-service | C-03 | Each person's starred templates (user, template, when). Removed with the template |
| `campaign_outbox_event` | campaign-service | D-03 | Events waiting to be delivered (transactional outbox) |
| `campaign_processed_event` | campaign-service | D-03 | Events each handler already processed (idempotency) |
| `campaign` | campaign-service | D-03 | Campaigns: name, internal description, type (regular), status (draft; the other seven statuses come with sending and scheduling), recipients (audience-service list, group and segment ids to send to and to leave out, as JSON) with the count and summary when saved, sender (delivery-service id, with its name and address as shown), reply-to, subject, preview text, send time (now, or scheduled time and time zone), its email (content-service id), owner and last editor, archived.; D-04: the owner's address (told when it is sent), the current send (id), when Send was pressed, sending started and ended, recipients, sent and failed counts, the failure reason. Only drafts change; drafts are deleted for good D-06: the OWN contact scope of whoever scheduled it. |
| `delivery_outbox_event` | delivery-service | D-02 | Events waiting to be delivered (transactional outbox) |
| `delivery_processed_event` | delivery-service | D-02 | Events each handler already processed (idempotency) |
| `email_provider` | delivery-service | D-02 | Email providers: name, kind (SMTP or Amazon SES through SMTP), host, port, security, SES region, user name, the password encrypted (envelope encryption, never returned), sending limits per second, hour and day, on or off, the default (at most one), and the last connection test. Deleted for good |
| `test_email` | delivery-service | D-02 | Test emails sent or tried: who, when, through which provider, to whom, the subject, the sender it came from (D-01; null for an address typed for the test), and the error if it failed. Counts each person's test emails per hour |
| `sending_domain` | delivery-service | D-01 | Sending domains: name (lower-case ASCII), ownership token, DKIM selector and public key, the DKIM private key encrypted (never returned), who added it (told about changes), and the last DNS check: status (pending, verified, needs attention), ownership, DKIM, SPF and DMARC found or not, the SPF and DMARC records found, the problem, when checked and when first verified. Deleted for good, only when no sender uses it. Since 2026-12-17 also the DKIM selectors of email providers the last check found (`provider_dkim_found`, for example selector1 of Microsoft 365) and a selector name typed for the provider (`dkim_custom_selector`). Since 2026-12-18 also `provider_id`: the email provider its emails go through (null: the default provider) |
| `sender` | delivery-service | D-01 | Senders: From address, From name, optional reply-to, the sending domain of its address when that domain is added (null otherwise), the default sender (at most one). Deleted for good |
| `delivery_setting` | delivery-service | D-01 | Sending rules, one row: whether senders need a verified domain (false by default). Changes are audited |
| `send_job` | delivery-service | D-04 | One send of a campaign: its subject, preview text, From (sender, name, address, reply-to), provider, the email HTML as it was when sent, how many recipients came in and whether all did, status (waiting, ready, sending, sent, failed), priority, failure reason, when it was made, started and finished, a worker's reservation D-06: also paused and cancelled. |
| `send_message` | delivery-service | D-04 | One recipient's email in a send, and the sending log: contact, address, what personalizing needs (JSON), status (queued, sending, sent, deferred, failed, bounced), tries, next try, provider, Message-ID, the provider's answer or the error, when sent. Removed with its send D-06: also cancelled (not sent because the send was cancelled). T-01: also complained (marked as spam); a sent email can become bounced when a bounce report arrives later. |
| `bounce_mailbox` | delivery-service | T-01 | A mailbox bounce and complaint reports are read from over IMAP, read-only: name (unique), server, port, security, sign-in name, password (encrypted), folder, on/off; where reading reached (UIDVALIDITY, last UID), when last read, whether it worked and what happened, reports found. Removed softly. Changes are audited, except the reading columns |
| `bounce_event` | delivery-service | T-01 | One bounce or complaint: kind (hard, soft, blocked, complaint), address, the email it was about (send message, send, campaign, provider, From domain, when known), status code, what the server said, where it came from (refused while sending, a mailbox report, later a webhook) and a unique reference so nothing is counted twice, whether the address was suppressed, when it happened |
