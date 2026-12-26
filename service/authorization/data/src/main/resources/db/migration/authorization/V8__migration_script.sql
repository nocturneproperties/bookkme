ALTER TABLE authentication ADD COLUMN IF NOT EXISTS deletion_request VARCHAR(16) NOT NULL DEFAULT 'NONE';
CREATE INDEX IF NOT EXISTS authentication_deletion_request ON authentication (deletion_request);
