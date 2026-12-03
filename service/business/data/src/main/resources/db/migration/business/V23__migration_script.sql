ALTER TABLE employee ADD COLUMN IF NOT EXISTS label_encrypted VARBINARY(429) NULL;
ALTER TABLE business ADD COLUMN IF NOT EXISTS schedule_set BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE business
SET schedule_set = TRUE
WHERE working_days <> 62
    OR EXISTS (SELECT 1 FROM business_day_offs d WHERE d.business_id = business.id)
    OR NOT EXISTS (
        SELECT 1
        FROM business_working_hours h
        WHERE h.business_id = business.id
        HAVING COUNT(*) = 7
            AND COUNT(DISTINCT h.day_of_week) = 7
            AND SUM(h.start_time = '09:00:00' AND h.end_time = '17:00:00') = 7
    );
