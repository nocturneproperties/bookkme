ALTER TABLE appointment ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL;
ALTER TABLE appointment_request ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL,
    ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP(6) NULL,
    ADD INDEX IF NOT EXISTS appointment_request_pending (business_id, status, date_start, employee_id, date_end);
ALTER TABLE appointment_settings ADD COLUMN IF NOT EXISTS online_booking_paused BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS max_booking_days_ahead INT NOT NULL DEFAULT 730;
CREATE TABLE IF NOT EXISTS appointment_extra_work_day (id BINARY(16) PRIMARY KEY, createdAt TIMESTAMP(6) NOT NULL, updatedAt TIMESTAMP(6) NULL, business_id BINARY(16) NOT NULL, `date` DATE NOT NULL, start_time TIME NOT NULL, end_time TIME NOT NULL, INDEX appointment_extra_work_day_business_id_date (business_id, `date`), CONSTRAINT fk_appointment_extra_work_day_business_id__id FOREIGN KEY (business_id) REFERENCES business_has_appointments(id) ON DELETE CASCADE ON UPDATE RESTRICT);
CREATE TABLE IF NOT EXISTS business_day_summary_done (business_id BINARY(16) NOT NULL, `day` DATE NOT NULL, day_starts_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (business_id, `day`), INDEX business_day_summary_done_day (`day`), CONSTRAINT fk_business_day_summary_done_business_id__id FOREIGN KEY (business_id) REFERENCES business_has_appointments(id) ON DELETE CASCADE ON UPDATE RESTRICT);
