-- Prepaid UPI passes modeled on jobmailer.in: fixed-term passes paid once by
-- direct UPI (no auto-renewal), UPI reference (UTR) submission, admin
-- approve/reject/refund, plus admin-managed plans and UPI settings.

CREATE TABLE IF NOT EXISTS billing_plans (
    id                BIGSERIAL PRIMARY KEY,
    code              TEXT    NOT NULL UNIQUE,
    name              TEXT    NOT NULL,
    description       TEXT    NOT NULL DEFAULT '',
    included_requests INTEGER NOT NULL DEFAULT 0,
    options           TEXT    NOT NULL DEFAULT '[]',
    active            INTEGER NOT NULL DEFAULT 1,
    sort_order        INTEGER NOT NULL DEFAULT 0,
    created_at        TEXT    NOT NULL,
    updated_at        TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS billing_settings (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS payments (
    id                   BIGSERIAL PRIMARY KEY,
    ref                  TEXT   NOT NULL UNIQUE,
    user_id              BIGINT NOT NULL REFERENCES access_users(id) ON DELETE CASCADE,
    purpose              TEXT   NOT NULL DEFAULT 'subscription',
    plan_code            TEXT   NOT NULL,
    plan_name            TEXT   NOT NULL,
    days                 INTEGER NOT NULL,
    base_paise           BIGINT NOT NULL,
    amount_paise         BIGINT NOT NULL,
    currency             TEXT   NOT NULL DEFAULT 'INR',
    status               TEXT   NOT NULL DEFAULT 'open',
    upi_id               TEXT   NOT NULL,
    upi_ref              TEXT,
    customer_note        TEXT,
    customer_reported_at TEXT,
    verified_at          TEXT,
    verified_by          TEXT,
    rejected_at          TEXT,
    rejection_note       TEXT,
    refunded_at          TEXT,
    refund_note          TEXT,
    subscription_id      BIGINT,
    created_at           TEXT   NOT NULL,
    updated_at           TEXT   NOT NULL
);

CREATE INDEX IF NOT EXISTS payments_user_idx ON payments (user_id, status);
CREATE INDEX IF NOT EXISTS payments_status_idx ON payments (status, created_at);
CREATE INDEX IF NOT EXISTS payments_plan_idx ON payments (plan_code);

ALTER TABLE subscriptions ADD COLUMN IF NOT EXISTS source TEXT NOT NULL DEFAULT 'razorpay';
ALTER TABLE subscriptions ADD COLUMN IF NOT EXISTS payment_id BIGINT;
