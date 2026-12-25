-- The values of each rejected import row (mapped field -> value), so the row can be corrected in the app
-- and imported again; the file itself is deleted when the import ends. A table of its own, beside
-- contact_import_error, so no existing table changes. IF NOT EXISTS: the database is shared by
-- installations (this table was found already made once), and the migration must not stop a start.
CREATE TABLE IF NOT EXISTS contact_import_rejected_row (
    import_id  uuid    NOT NULL,
    row_number integer NOT NULL,
    row_values jsonb   NOT NULL,
    PRIMARY KEY (import_id, row_number)
);
