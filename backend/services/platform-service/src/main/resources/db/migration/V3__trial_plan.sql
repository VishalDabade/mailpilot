-- Trial plan for sign-up (module 5.1). PLACEHOLDER limits and length: the scope does not define plans
-- or prices (G-07); the product owner sets the real values in the platform console.
INSERT INTO plan (id, code, name, tier, status, billing_interval, price, currency, trial_length_value, public, created_at, version)
VALUES (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'TRIAL', 'Free trial', 'TRIAL', 'ACTIVE', NULL, 0, 'INR', 14, TRUE,
        UTC_TIMESTAMP(6), 0);

INSERT INTO plan_limit (plan_id, metric, limit_value, enforcement) VALUES
    (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'CONTACTS',         1000, 'HARD'),
    (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'EMAILS_PER_CYCLE', 5000, 'HARD'),
    (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'USERS',            3,    'HARD'),
    (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'WORKSPACES',       1,    'HARD'),
    (UUID_TO_BIN('0193a000-0000-7000-8000-00000000a001'), 'DOMAINS',          1,    'HARD');
