ALTER TABLE appointment_permission_grants ADD COLUMN IF NOT EXISTS source_updated_at TIMESTAMP(6) NULL;
