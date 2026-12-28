ALTER TABLE appointment_settings ADD COLUMN IF NOT EXISTS min_booking_notice_minutes INT NOT NULL DEFAULT 0;
