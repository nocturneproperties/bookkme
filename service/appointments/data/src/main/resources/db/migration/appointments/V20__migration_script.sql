ALTER TABLE appointment_permission_grants ADD COLUMN IF NOT EXISTS changed_at TIMESTAMP(6) NULL;
