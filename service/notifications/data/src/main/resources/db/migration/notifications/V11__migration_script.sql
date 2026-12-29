ALTER TABLE device ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
ALTER TABLE notification_telegram_targets ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
CREATE TABLE IF NOT EXISTS deleted_device (auth_id BINARY(16) NOT NULL, device_uuid BINARY(16) NOT NULL, deleted_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (auth_id, device_uuid));
