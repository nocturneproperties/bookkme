ALTER TABLE appointment ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL;
ALTER TABLE appointment_request ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL;
