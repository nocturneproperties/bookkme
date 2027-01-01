ALTER TABLE appointment_permission_grants ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
ALTER TABLE exhausted_event ADD COLUMN IF NOT EXISTS delayed_attempts INT NOT NULL DEFAULT 0, ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP(6) NULL, ADD COLUMN IF NOT EXISTS taken_until TIMESTAMP(6) NULL;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS taken_until TIMESTAMP(6) NULL;
UPDATE appointment_permission_grants SET source_updated_at = COALESCE(updatedAt, createdAt) WHERE source_updated_at IS NULL;
ALTER TABLE exhausted_event ADD COLUMN IF NOT EXISTS trace VARCHAR(255) NULL;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS trace VARCHAR(255) NULL;
DELETE FROM feature_flag WHERE name = 'booking_subscription';
