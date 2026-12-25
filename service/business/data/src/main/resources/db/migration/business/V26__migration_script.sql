ALTER TABLE client ADD COLUMN IF NOT EXISTS suspended_at TIMESTAMP(6) NULL;

UPDATE client SET details_updated_at = created_at WHERE details_updated_at IS NULL;

ALTER TABLE client MODIFY COLUMN details_updated_at TIMESTAMP(6) NOT NULL;
