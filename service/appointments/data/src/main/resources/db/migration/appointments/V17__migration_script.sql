ALTER TABLE appointment ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL;
ALTER TABLE appointment_request ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL,
    ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP(6) NULL,
    ADD INDEX IF NOT EXISTS appointment_request_pending (business_id, status, date_start, employee_id, date_end);
ALTER TABLE appointment_settings ADD COLUMN IF NOT EXISTS online_booking_paused BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS max_booking_days_ahead INT NOT NULL DEFAULT 730;
