UPDATE notification_email_targets SET source_updated_at = createdAt WHERE source_updated_at IS NULL;

ALTER TABLE notification_email_targets MODIFY COLUMN source_updated_at TIMESTAMP(6) NOT NULL;
