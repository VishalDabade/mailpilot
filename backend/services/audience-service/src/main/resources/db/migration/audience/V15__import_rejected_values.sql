-- The values of each rejected import row (mapped field -> value), so the row can be corrected in the app
-- and imported again; the file itself is deleted when the import ends. A table of its own, beside
-- contact_import_error, so no existing table changes. Removed with the import (see ImportService).
CREATE TABLE contact_import_rejected_row (
    import_id  uuid    NOT NULL,
    row_number integer NOT NULL,
    row_values jsonb   NOT NULL,
    PRIMARY KEY (import_id, row_number)
);
