ALTER TABLE appointment_permission_grants ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
ALTER TABLE exhausted_event ADD COLUMN IF NOT EXISTS delayed_attempts INT NOT NULL DEFAULT 0, ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP(6) NULL;
