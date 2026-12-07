ALTER TABLE notification_settings ADD COLUMN IF NOT EXISTS personal_appointments_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE notification_settings ADD COLUMN IF NOT EXISTS personal_reminders_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE notification_settings ADD COLUMN IF NOT EXISTS business_appointments_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE notification_settings ADD COLUMN IF NOT EXISTS business_reminders_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification_settings ADD COLUMN IF NOT EXISTS business_schedule_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE notification_settings ALTER COLUMN business_schedule_enabled SET DEFAULT FALSE;
UPDATE notification_settings SET personal_appointments_enabled = appointment_enabled, personal_reminders_enabled = appointment_enabled, business_appointments_enabled = appointment_enabled;
ALTER TABLE notification_settings ALTER COLUMN appointment_enabled SET DEFAULT TRUE;
