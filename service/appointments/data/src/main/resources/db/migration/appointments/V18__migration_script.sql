CREATE TABLE IF NOT EXISTS feature_flag (name VARCHAR(64) NOT NULL PRIMARY KEY, enabled BOOLEAN DEFAULT FALSE NOT NULL, visible_to_apps BOOLEAN NOT NULL);
INSERT IGNORE INTO feature_flag (name, visible_to_apps) VALUES ('booking_subscription', TRUE);
