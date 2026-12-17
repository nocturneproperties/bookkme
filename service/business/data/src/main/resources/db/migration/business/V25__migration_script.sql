ALTER TABLE employee ADD COLUMN IF NOT EXISTS leaves_at TIMESTAMP(6) NULL, ADD COLUMN IF NOT EXISTS follows_business_schedule BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE business ADD COLUMN IF NOT EXISTS logo_version VARCHAR(16) NULL;
CREATE TABLE IF NOT EXISTS business_logo (business_id BINARY(16) NOT NULL, format VARCHAR(8) NOT NULL, image MEDIUMBLOB NOT NULL, PRIMARY KEY (business_id), CONSTRAINT fk_business_logo_business_id__id FOREIGN KEY (business_id) REFERENCES business(id) ON DELETE CASCADE ON UPDATE RESTRICT);
UPDATE employee e JOIN business b ON b.id = e.business_id AND b.user_id = e.user_id JOIN (SELECT business_id FROM employee GROUP BY business_id HAVING COUNT(*) = 1) sole ON sole.business_id = e.business_id SET e.follows_business_schedule = TRUE;
DELETE ewh FROM employee_working_hours ewh JOIN employee e ON e.id = ewh.employee_id WHERE e.follows_business_schedule = TRUE;
INSERT INTO employee_working_hours (id, createdAt, employee_id, day_of_week, start_time, end_time) SELECT UNHEX(REPLACE(UUID(), '-', '')), UTC_TIMESTAMP(6), e.id, bwh.day_of_week, bwh.start_time, bwh.end_time FROM employee e JOIN business_working_hours bwh ON bwh.business_id = e.business_id WHERE e.follows_business_schedule = TRUE;
UPDATE employee e JOIN business b ON b.id = e.business_id SET e.working_days = b.working_days, e.updatedAt = UTC_TIMESTAMP(6) WHERE e.follows_business_schedule = TRUE;
