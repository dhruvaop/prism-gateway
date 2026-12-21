-- Database-level guards for prepaid UPI payments.
-- One UTR can fund only one paid pass, and each open payment must keep its
-- unique paise suffix even when several gateways approve at the same time.

CREATE UNIQUE INDEX IF NOT EXISTS payments_paid_upi_ref_uidx
    ON payments (upi_ref)
    WHERE status = 'paid' AND upi_ref IS NOT NULL AND btrim(upi_ref) <> '';

CREATE UNIQUE INDEX IF NOT EXISTS payments_open_amount_uidx
    ON payments (amount_paise)
    WHERE status = 'open';
