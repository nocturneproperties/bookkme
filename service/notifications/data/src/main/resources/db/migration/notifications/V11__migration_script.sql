ALTER TABLE exhausted_event ADD COLUMN IF NOT EXISTS delayed_attempts INT NOT NULL DEFAULT 0, ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP(6) NULL, ADD COLUMN IF NOT EXISTS taken_until TIMESTAMP(6) NULL;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS taken_until TIMESTAMP(6) NULL;
ALTER TABLE device ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
ALTER TABLE notification_telegram_targets ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
CREATE TABLE IF NOT EXISTS deleted_device (auth_id BINARY(16) NOT NULL, device_uuid BINARY(16) NOT NULL, deleted_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (auth_id, device_uuid));
UPDATE device SET source_updated_at = COALESCE(updatedAt, createdAt) WHERE source_updated_at IS NULL;
UPDATE notification_telegram_targets SET source_updated_at = COALESCE(updatedAt, createdAt) WHERE source_updated_at IS NULL;
ALTER TABLE exhausted_event ADD COLUMN IF NOT EXISTS trace VARCHAR(255) NULL;
ALTER TABLE outbox_event ADD COLUMN IF NOT EXISTS trace VARCHAR(255) NULL;
