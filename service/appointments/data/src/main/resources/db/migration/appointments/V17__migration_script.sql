ALTER TABLE appointment ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL,
    ADD COLUMN IF NOT EXISTS reference INT NULL;
ALTER TABLE appointment_request ADD COLUMN IF NOT EXISTS employee_removed_at TIMESTAMP(6) NULL,
    ADD COLUMN IF NOT EXISTS edited_at TIMESTAMP(6) NULL,
    ADD COLUMN IF NOT EXISTS reference INT NULL,
    ADD INDEX IF NOT EXISTS appointment_request_pending (business_id, status, date_start, employee_id, date_end);
ALTER TABLE appointment_settings ADD COLUMN IF NOT EXISTS online_booking_paused BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS max_booking_days_ahead INT NOT NULL DEFAULT 730;
CREATE TABLE IF NOT EXISTS appointment_extra_work_day (id BINARY(16) PRIMARY KEY, createdAt TIMESTAMP(6) NOT NULL, updatedAt TIMESTAMP(6) NULL, business_id BINARY(16) NOT NULL, `date` DATE NOT NULL, start_time TIME NOT NULL, end_time TIME NOT NULL, INDEX appointment_extra_work_day_business_id_date (business_id, `date`), CONSTRAINT fk_appointment_extra_work_day_business_id__id FOREIGN KEY (business_id) REFERENCES business_has_appointments(id) ON DELETE CASCADE ON UPDATE RESTRICT);
CREATE TABLE IF NOT EXISTS business_day_summary_done (business_id BINARY(16) NOT NULL, `day` DATE NOT NULL, day_starts_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (business_id, `day`), INDEX business_day_summary_done_day (`day`), CONSTRAINT fk_business_day_summary_done_business_id__id FOREIGN KEY (business_id) REFERENCES business_has_appointments(id) ON DELETE CASCADE ON UPDATE RESTRICT);
CREATE TABLE IF NOT EXISTS appointment_reference_backfill_key (business_id BINARY(16) PRIMARY KEY, multiplier INT NOT NULL, addend INT NOT NULL);
INSERT IGNORE INTO appointment_reference_backfill_key (business_id, multiplier, addend)
    SELECT id, 30 * FLOOR(RAND() * 300000) + ELT(1 + FLOOR(RAND() * 8), 1, 7, 11, 13, 17, 19, 23, 29), FLOOR(RAND() * 9000000)
    FROM business_has_appointments;
CREATE TABLE IF NOT EXISTS appointment_reference_backfill (id BINARY(16) PRIMARY KEY, reference INT NOT NULL);
INSERT IGNORE INTO appointment_reference_backfill (id, reference)
    SELECT numbered.id, 1000000 + MOD((numbered.booking_number - 1) * backfill_key.multiplier + backfill_key.addend, 9000000)
    FROM (
        SELECT booking.id, booking.business_id,
            ROW_NUMBER() OVER (PARTITION BY booking.business_id ORDER BY RAND()) AS booking_number
        FROM (
            SELECT stored_request.id, stored_request.business_id FROM appointment_request stored_request
            WHERE stored_request.reference IS NULL
            UNION ALL
            SELECT booked.id, booked.business_id FROM appointment booked
            WHERE booked.reference IS NULL AND NOT EXISTS (
                SELECT 1 FROM appointment_request approved
                WHERE approved.business_id = booked.business_id AND approved.status = 1
                    AND approved.createdAt = booked.requested_at
            )
        ) booking
    ) numbered
    JOIN appointment_reference_backfill_key backfill_key ON backfill_key.business_id = numbered.business_id;
UPDATE appointment_request stored_request JOIN appointment_reference_backfill backfill ON backfill.id = stored_request.id
    SET stored_request.reference = backfill.reference WHERE stored_request.reference IS NULL;
UPDATE appointment booked JOIN appointment_reference_backfill backfill ON backfill.id = booked.id
    SET booked.reference = backfill.reference WHERE booked.reference IS NULL;
UPDATE appointment booked JOIN appointment_request approved
    ON approved.business_id = booked.business_id AND approved.status = 1 AND approved.createdAt = booked.requested_at
    SET booked.reference = approved.reference WHERE booked.reference IS NULL;
DROP TABLE IF EXISTS appointment_reference_backfill;
DROP TABLE IF EXISTS appointment_reference_backfill_key;
ALTER TABLE appointment_request MODIFY COLUMN IF EXISTS reference INT NOT NULL,
    ADD UNIQUE INDEX IF NOT EXISTS appointment_request_business_reference (business_id, reference);
ALTER TABLE appointment MODIFY COLUMN IF EXISTS reference INT NOT NULL,
    ADD UNIQUE INDEX IF NOT EXISTS appointment_business_reference (business_id, reference);
