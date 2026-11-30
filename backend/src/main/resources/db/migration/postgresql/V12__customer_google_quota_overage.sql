-- Customer Google sign-in, per-key request quota and Razorpay overage top-ups.
-- Applied manually on Nile because Flyway cannot run there; production keeps
-- SPRING_FLYWAY_ENABLED=false and the application uses IF NOT EXISTS guards.

ALTER TABLE auth_users ADD COLUMN IF NOT EXISTS google_sub TEXT;
ALTER TABLE access_users ADD COLUMN IF NOT EXISTS google_sub TEXT;

CREATE TABLE IF NOT EXISTS admission_slots (
    key_ref    TEXT    NOT NULL,
    slot_no    INTEGER NOT NULL,
    owner      TEXT    NOT NULL,
    expires_at BIGINT  NOT NULL,
    PRIMARY KEY (key_ref, slot_no)
);

CREATE INDEX IF NOT EXISTS admission_slots_key_idx
    ON admission_slots (key_ref, expires_at);

CREATE TABLE IF NOT EXISTS quota_allowances (
    key_ref   TEXT    NOT NULL,
    month     TEXT    NOT NULL,
    allowance INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (key_ref, month)
);

CREATE TABLE IF NOT EXISTS overage_topups (
    id                  BIGSERIAL PRIMARY KEY,
    user_id             BIGINT NOT NULL,
    virtual_key         TEXT,
    month               TEXT NOT NULL,
    order_id            TEXT NOT NULL UNIQUE,
    allowance           INTEGER NOT NULL,
    amount_paise        INTEGER NOT NULL,
    currency            TEXT NOT NULL,
    status              TEXT NOT NULL,
    razorpay_payment_id TEXT,
    created_at          TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS overage_topups_user_idx
    ON overage_topups (user_id, month);

-- One administrator for this control plane. Older test/demo administrators
-- are demoted rather than deleted so real customer data is preserved.
UPDATE auth_users
   SET role = 'USER'
 WHERE role = 'ADMIN'
   AND lower(email) <> 'dhruvabhattacharya130102@gmail.com';
