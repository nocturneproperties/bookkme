CREATE DATABASE IF NOT EXISTS operations;
CREATE TABLE IF NOT EXISTS operations.operation_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  operator VARCHAR(31) NOT NULL,
  command VARCHAR(64) NOT NULL,
  request_number INT UNSIGNED NOT NULL,
  result VARCHAR(255) NOT NULL
);

SET SESSION sql_log_bin = 0;

CREATE USER IF NOT EXISTS 'bookkme_operations'@'localhost' ACCOUNT LOCK;
ALTER USER 'bookkme_operations'@'localhost' ACCOUNT LOCK;
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'bookkme_operations'@'localhost';
GRANT SELECT (id, email_index) ON `user`.profile TO 'bookkme_operations'@'localhost';
GRANT SELECT, UPDATE (recovery_allowed_until, recovery_notice, deletion_hold, dormancy_stage, dormancy_warned_at, deletion_request)
  ON `authorization`.authentication TO 'bookkme_operations'@'localhost';
GRANT SELECT ON `authorization`.account_deletion TO 'bookkme_operations'@'localhost';
GRANT SELECT (user_id, reapply_requested), INSERT (user_id, erased_at, reapply_requested)
  ON `authorization`.erased_account TO 'bookkme_operations'@'localhost';
GRANT SELECT (user_id) ON business.business TO 'bookkme_operations'@'localhost';
GRANT SELECT, INSERT, UPDATE (announced_at, change_en, change_uk, change_pl) ON `user`.legal_document_version
  TO 'bookkme_operations'@'localhost';
GRANT SELECT, INSERT ON `user`.legal_document_notice TO 'bookkme_operations'@'localhost';
GRANT SELECT, UPDATE (enabled) ON appointments.feature_flag TO 'bookkme_operations'@'localhost';
GRANT SELECT, UPDATE (enabled) ON billing.feature_flag TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON appointments.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON `authorization`.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON billing.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON business.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON notifications.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (original_topic, createdAt, replay_requested), UPDATE (replay_requested) ON `user`.exhausted_event
  TO 'bookkme_operations'@'localhost';
GRANT SELECT (auth_id) ON `authorization`.telegram_identity TO 'bookkme_operations'@'localhost';
GRANT SELECT (id, user_id) ON notifications.notification_settings TO 'bookkme_operations'@'localhost';
GRANT SELECT (settings_id, channel, enabled) ON notifications.notification_channels TO 'bookkme_operations'@'localhost';
GRANT SELECT (user_id, notification_token) ON notifications.device TO 'bookkme_operations'@'localhost';
GRANT SELECT (user_id) ON notifications.notification_email_targets TO 'bookkme_operations'@'localhost';
GRANT SELECT (user_id) ON notifications.notification_telegram_targets TO 'bookkme_operations'@'localhost';
GRANT INSERT ON operations.operation_record TO 'bookkme_operations'@'localhost';
GRANT EXECUTE ON operations.* TO 'bookkme_operations'@'localhost';

DELIMITER ;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.find_account(IN p_email_index CHAR(44))
SQL SECURITY DEFINER
BEGIN
  SELECT
    LOWER(HEX(a.user_id)) AS account,
    CASE
      WHEN e.user_id IS NOT NULL THEN 'erasure requested'
      WHEN a.deletion_request = 'SCHEDULE' THEN 'deletion requested'
      WHEN a.deletion_request = 'CANCEL' THEN 'cancellation requested'
      WHEN a.demo_expires_at IS NOT NULL THEN 'demo'
      WHEN d.auth_id IS NOT NULL THEN 'deletion scheduled'
      WHEN a.dormancy_stage > 0 THEN 'dormant'
      ELSE 'active'
    END AS state,
    FLOOR(UNIX_TIMESTAMP(d.deletes_at)) AS deletes_at,
    a.deletion_hold AS hold,
    IF(a.recovery_allowed_until > NOW(6), FLOOR(UNIX_TIMESTAMP(a.recovery_allowed_until)), NULL) AS recovery_until,
    (SELECT COUNT(b.user_id) FROM business.business b WHERE b.user_id = a.user_id) AS businesses
  FROM `user`.profile p
  JOIN `authorization`.authentication a ON a.user_id = p.id
  LEFT JOIN `authorization`.account_deletion d ON d.auth_id = a.id
  LEFT JOIN `authorization`.erased_account e ON e.user_id = a.user_id AND e.reapply_requested
  WHERE p.email_index = p_email_index;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.lock_account(
  IN p_email_index CHAR(44), IN p_account CHAR(32),
  OUT p_auth_id BINARY(16), OUT p_is_held BOOLEAN, OUT p_is_erasing BOOLEAN, OUT p_deletion_request VARCHAR(16)
)
SQL SECURITY DEFINER
BEGIN
  SELECT id, deletion_hold, deletion_request INTO p_auth_id, p_is_held, p_deletion_request
  FROM `authorization`.authentication WHERE user_id = UNHEX(p_account) FOR UPDATE;
  IF p_auth_id IS NULL OR NOT EXISTS (SELECT 1 FROM `user`.profile WHERE id = UNHEX(p_account) AND email_index = p_email_index) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is no longer the one that was shown. Nothing was changed.';
  END IF;
  SET p_is_erasing = EXISTS (SELECT 1 FROM `authorization`.erased_account WHERE user_id = UNHEX(p_account) AND reapply_requested);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.hold_account(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_held, v_is_erasing BOOLEAN;
  DECLARE v_deletion_request VARCHAR(16);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  CALL operations.lock_account(p_email_index, p_account, v_auth_id, v_is_held, v_is_erasing, v_deletion_request);
  IF v_is_held THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is already on hold. Nothing was changed.';
  END IF;
  IF v_is_erasing THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account''s erasure is already requested, so it can''t be held any more. Nothing was changed.';
  END IF;
  IF v_deletion_request = 'SCHEDULE' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The server is just scheduling the account''s deletion. Nothing was changed. Try again in a minute.';
  END IF;

  UPDATE `authorization`.authentication
  SET deletion_hold = TRUE, dormancy_stage = 0, dormancy_warned_at = NULL WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'account hold', p_request, 'held');
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.release_account(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_held, v_is_erasing BOOLEAN;
  DECLARE v_deletion_request VARCHAR(16);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  CALL operations.lock_account(p_email_index, p_account, v_auth_id, v_is_held, v_is_erasing, v_deletion_request);
  IF NOT v_is_held THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account isn''t on hold. Nothing was changed.';
  END IF;

  UPDATE `authorization`.authentication SET deletion_hold = FALSE WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'account release', p_request, 'released');
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.erase_account(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_held, v_is_erasing BOOLEAN;
  DECLARE v_deletion_request VARCHAR(16);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  CALL operations.lock_account(p_email_index, p_account, v_auth_id, v_is_held, v_is_erasing, v_deletion_request);
  IF v_is_held THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is on hold, so it can''t be erased. Nothing was changed.';
  END IF;
  IF v_is_erasing OR v_deletion_request <> 'NONE' OR EXISTS (SELECT 1 FROM `authorization`.account_deletion WHERE auth_id = v_auth_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account''s deletion is already requested or scheduled. Nothing was changed.';
  END IF;

  UPDATE `authorization`.authentication SET deletion_request = 'SCHEDULE' WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'account erase', p_request, 'requested in 7 days');
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.erase_account_now(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32), IN p_businesses INT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_held, v_is_erasing BOOLEAN;
  DECLARE v_deletion_request VARCHAR(16);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  CALL operations.lock_account(p_email_index, p_account, v_auth_id, v_is_held, v_is_erasing, v_deletion_request);
  IF v_is_held THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is on hold, so it can''t be erased. Nothing was changed.';
  END IF;
  IF v_is_erasing THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account''s erasure is already requested. Nothing was changed.';
  END IF;
  IF (SELECT COUNT(user_id) FROM business.business WHERE user_id = UNHEX(p_account)) <> p_businesses THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account''s businesses changed since they were shown. Nothing was changed. Try again.';
  END IF;

  INSERT INTO `authorization`.erased_account (user_id, erased_at, reapply_requested) VALUES (UNHEX(p_account), NOW(6), TRUE);
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'account erase --now', p_request, 'requested');
  COMMIT;

  SELECT COUNT(user_id) AS requested FROM `authorization`.erased_account WHERE user_id = UNHEX(p_account);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.keep_account(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_held, v_is_erasing BOOLEAN;
  DECLARE v_deletion_request VARCHAR(16);
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  CALL operations.lock_account(p_email_index, p_account, v_auth_id, v_is_held, v_is_erasing, v_deletion_request);
  IF v_is_erasing THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is being erased, which can''t be cancelled. Nothing was changed.';
  END IF;
  IF v_deletion_request = 'CANCEL' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Cancelling the deletion is already requested. Nothing was changed.';
  END IF;
  IF v_deletion_request = 'NONE' AND NOT EXISTS (SELECT 1 FROM `authorization`.account_deletion WHERE auth_id = v_auth_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'No deletion is scheduled for the account. Nothing was changed.';
  END IF;

  UPDATE `authorization`.authentication SET deletion_request = IF(EXISTS (SELECT 1 FROM `authorization`.account_deletion WHERE auth_id = v_auth_id), 'CANCEL', 'NONE') WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'account keep', p_request, 'cancellation requested');
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.open_recovery(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32), IN p_hours INT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_demo BOOLEAN;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  SELECT id, demo_expires_at IS NOT NULL INTO v_auth_id, v_is_demo
  FROM `authorization`.authentication WHERE user_id = UNHEX(p_account) FOR UPDATE;
  IF v_auth_id IS NULL OR NOT EXISTS (SELECT 1 FROM `user`.profile WHERE id = UNHEX(p_account) AND email_index = p_email_index) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is no longer the one that was shown. Nothing was changed.';
  END IF;
  IF v_is_demo THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This is a demo account, which can''t be recovered. Nothing was changed.';
  END IF;

  UPDATE `authorization`.authentication SET recovery_allowed_until = NOW(6) + INTERVAL p_hours HOUR WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'recovery open', p_request, CONCAT('opened for ', p_hours, ' hours'));
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.close_recovery(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_email_index CHAR(44), IN p_account CHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_auth_id BINARY(16);
  DECLARE v_is_open BOOLEAN;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  SELECT id, COALESCE(recovery_allowed_until > NOW(6), FALSE) INTO v_auth_id, v_is_open
  FROM `authorization`.authentication WHERE user_id = UNHEX(p_account) FOR UPDATE;
  IF v_auth_id IS NULL OR NOT EXISTS (SELECT 1 FROM `user`.profile WHERE id = UNHEX(p_account) AND email_index = p_email_index) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The account is no longer the one that was shown. Nothing was changed.';
  END IF;
  IF NOT v_is_open THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Recovery is already closed. Nothing was changed.';
  END IF;

  UPDATE `authorization`.authentication SET recovery_allowed_until = NULL, recovery_notice = 'DONE' WHERE id = v_auth_id;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'recovery close', p_request, 'closed');
  COMMIT;

  CALL operations.find_account(p_email_index);
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.count_waiting_recoveries()
SQL SECURITY DEFINER
BEGIN
  SELECT COUNT(*) AS waiting FROM `authorization`.authentication
  WHERE recovery_notice = 'WAITING' AND recovery_allowed_until IS NOT NULL AND demo_expires_at IS NULL;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.announce_recovery(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_expected INT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_requested INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  UPDATE `authorization`.authentication SET recovery_notice = 'REQUESTED'
  WHERE recovery_notice = 'WAITING' AND recovery_allowed_until IS NOT NULL AND demo_expires_at IS NULL;
  SET v_requested = ROW_COUNT();
  IF v_requested <> p_expected THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The number of waiting accounts changed since it was shown. Nothing was changed. Try again.';
  END IF;

  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'recovery announce', p_request, CONCAT('requested for ', v_requested, ' accounts'));
  COMMIT;

  SELECT v_requested AS requested, COUNT(*) AS waiting FROM `authorization`.authentication
  WHERE recovery_notice = 'WAITING' AND recovery_allowed_until IS NOT NULL AND demo_expires_at IS NULL;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.check_legal_version(
  IN p_document VARCHAR(32), IN p_version VARCHAR(32), IN p_effective BIGINT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  SELECT
    (SELECT version FROM `user`.legal_document_version
     WHERE `document` = p_document AND effective_at <= NOW(6) ORDER BY effective_at DESC LIMIT 1) AS in_effect,
    EXISTS (SELECT 1 FROM `user`.legal_document_version WHERE `document` = p_document AND version = p_version) AS published,
    FROM_UNIXTIME(p_effective) <= NOW(6) AS at_once,
    EXISTS (
      SELECT 1 FROM `user`.legal_document_version
      WHERE `document` = p_document AND effective_at >= FROM_UNIXTIME(p_effective)
        AND (effective_at <= NOW(6) OR effective_at = FROM_UNIXTIME(p_effective))
    ) AS superseded;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.publish_legal_version(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED,
  IN p_document VARCHAR(32), IN p_version VARCHAR(32), IN p_url VARCHAR(512), IN p_effective BIGINT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  IF EXISTS (
    SELECT 1 FROM `user`.legal_document_version WHERE `document` = p_document AND version = p_version FOR UPDATE
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This version is already published. Nothing was changed.';
  END IF;
  IF EXISTS (
    SELECT 1 FROM `user`.legal_document_version
    WHERE `document` = p_document AND effective_at >= FROM_UNIXTIME(p_effective)
      AND (effective_at <= NOW(6) OR effective_at = FROM_UNIXTIME(p_effective))
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Another version took effect later or takes effect at the same time, so this one would never apply. Nothing was changed.';
  END IF;

  INSERT INTO `user`.legal_document_version (`document`, version, url, effective_at)
  VALUES (p_document, p_version, p_url, FROM_UNIXTIME(p_effective));
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'legal publish', p_request, CONCAT(p_document, ' ', p_version, ' published'));
  COMMIT;

  SELECT url, FLOOR(UNIX_TIMESTAMP(effective_at)) AS effective
  FROM `user`.legal_document_version WHERE `document` = p_document AND version = p_version;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.check_legal_announcement(
  IN p_document VARCHAR(32), IN p_version VARCHAR(32)
)
SQL SECURITY DEFINER
BEGIN
  WITH person AS (
    SELECT
      a.demo_expires_at IS NOT NULL AS is_demo,
      t.auth_id IS NOT NULL AS uses_telegram,
      s.id IS NOT NULL AND EXISTS (
        SELECT 1 FROM notifications.notification_email_targets e WHERE e.user_id = p.id
      ) AS has_email,
      EXISTS (
        SELECT 1 FROM notifications.notification_channels c
        WHERE c.settings_id = s.id AND c.channel = 2 AND c.enabled
      ) AND EXISTS (
        SELECT 1 FROM notifications.device d WHERE d.user_id = p.id AND d.notification_token IS NOT NULL
      ) AS has_push,
      s.id IS NOT NULL AND EXISTS (
        SELECT 1 FROM notifications.notification_telegram_targets g WHERE g.user_id = p.id
      ) AS has_telegram
    FROM `user`.profile p
    JOIN `authorization`.authentication a ON a.user_id = p.id
    LEFT JOIN `authorization`.telegram_identity t ON t.auth_id = a.id
    LEFT JOIN notifications.notification_settings s ON s.user_id = p.id
    WHERE NOT EXISTS (SELECT 1 FROM `authorization`.erased_account e WHERE e.user_id = p.id AND e.reapply_requested)
      AND (p_document <> 'DATA_PROCESSING_AGREEMENT' OR EXISTS (SELECT 1 FROM business.business b WHERE b.user_id = p.id))
  ), reach AS (
    SELECT
      COUNT(*) AS accounts,
      COUNT(IF(has_email AND NOT is_demo AND NOT uses_telegram, 1, NULL)) AS email,
      COUNT(IF(has_email AND uses_telegram, 1, NULL)) AS email_unsure,
      COUNT(IF(has_push, 1, NULL)) AS push,
      COUNT(IF(has_telegram, 1, NULL)) AS telegram,
      COUNT(IF((has_email AND NOT is_demo AND NOT uses_telegram) OR has_push OR has_telegram, NULL, 1)) AS unreached
    FROM person
  )
  SELECT
    FLOOR(UNIX_TIMESTAMP(v.effective_at)) AS effective,
    TIMESTAMPDIFF(SECOND, NOW(6), v.effective_at) AS seconds_left,
    FLOOR(UNIX_TIMESTAMP(v.announced_at)) AS announced,
    (SELECT COUNT(*) FROM `user`.legal_document_notice WHERE `document` = p_document AND version = p_version) AS marked,
    (SELECT COUNT(*) FROM `user`.legal_document_notice) AS waiting,
    r.accounts, r.email, r.email_unsure, r.push, r.telegram, r.unreached
  FROM reach r
  LEFT JOIN `user`.legal_document_version v ON v.`document` = p_document AND v.version = p_version;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.announce_legal_version(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED,
  IN p_document VARCHAR(32), IN p_version VARCHAR(32), IN p_expected INT UNSIGNED,
  IN p_change_en VARCHAR(400), IN p_change_uk VARCHAR(400), IN p_change_pl VARCHAR(400)
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_effective_at, v_announced_at TIMESTAMP(6) DEFAULT NULL;
  DECLARE v_marked INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
  START TRANSACTION;
  SELECT effective_at, announced_at INTO v_effective_at, v_announced_at
  FROM `user`.legal_document_version WHERE `document` = p_document AND version = p_version FOR UPDATE;
  IF v_effective_at IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This version isn''t published. Nothing was changed.';
  END IF;
  IF v_announced_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This version is already announced. Nothing was changed.';
  END IF;
  IF v_effective_at <= NOW(6) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'This version is already in effect. Nothing was changed.';
  END IF;

  INSERT INTO `user`.legal_document_notice (`document`, version, user_id)
  SELECT p_document, p_version, p.id
  FROM `user`.profile p
  JOIN `authorization`.authentication a ON a.user_id = p.id
  WHERE NOT EXISTS (SELECT 1 FROM `authorization`.erased_account e WHERE e.user_id = p.id AND e.reapply_requested)
    AND (p_document <> 'DATA_PROCESSING_AGREEMENT' OR EXISTS (SELECT 1 FROM business.business b WHERE b.user_id = p.id));
  SET v_marked = ROW_COUNT();
  IF v_marked <> p_expected THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The number of accounts changed since it was shown. Nothing was changed. Try again.';
  END IF;

  UPDATE `user`.legal_document_version
  SET announced_at = NOW(6), change_en = p_change_en, change_uk = p_change_uk, change_pl = p_change_pl
  WHERE `document` = p_document AND version = p_version;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'legal announce', p_request, CONCAT(p_document, ' ', p_version, ' announced to ', v_marked, ' accounts'));
  COMMIT;

  SELECT v_marked AS marked, FLOOR(UNIX_TIMESTAMP(announced_at)) AS announced
  FROM `user`.legal_document_version WHERE `document` = p_document AND version = p_version;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.list_flags()
SQL SECURITY DEFINER
BEGIN
  WITH flag AS (
    SELECT 'appointments' AS service, name, enabled, visible_to_apps FROM appointments.feature_flag
    UNION ALL
    SELECT 'billing' AS service, name, enabled, visible_to_apps FROM billing.feature_flag
  )
  SELECT GROUP_CONCAT(
    CONCAT_WS(':', name, IF(enabled, 'on', 'off'), IF(visible_to_apps, 'apps', 'server'), service) ORDER BY name
  ) AS flags
  FROM flag;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.set_flag(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED, IN p_flag VARCHAR(64), IN p_enabled BOOLEAN
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_enabled BOOLEAN DEFAULT NULL;
  DECLARE v_service VARCHAR(16) DEFAULT 'appointments';
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  START TRANSACTION;
  SELECT enabled INTO v_enabled FROM appointments.feature_flag WHERE name = p_flag FOR UPDATE;
  IF v_enabled IS NULL THEN
    SET v_service = 'billing';
    SELECT enabled INTO v_enabled FROM billing.feature_flag WHERE name = p_flag FOR UPDATE;
  END IF;
  IF v_enabled IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The server doesn''t know this flag. Nothing was changed.';
  END IF;
  IF v_enabled = p_enabled THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The flag is already in this state. Nothing was changed.';
  END IF;

  IF v_service = 'appointments' THEN
    UPDATE appointments.feature_flag SET enabled = p_enabled WHERE name = p_flag;
  ELSE
    UPDATE billing.feature_flag SET enabled = p_enabled WHERE name = p_flag;
  END IF;
  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'flag set', p_request, CONCAT(p_flag, IF(p_enabled, ' on', ' off')));
  COMMIT;

  CALL operations.list_flags();
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.list_parked_events()
SQL SECURITY DEFINER
BEGIN
  WITH event AS (
    SELECT 'appointments' AS service, original_topic, createdAt, replay_requested FROM appointments.exhausted_event
    UNION ALL
    SELECT 'authorization' AS service, original_topic, createdAt, replay_requested FROM `authorization`.exhausted_event
    UNION ALL
    SELECT 'billing' AS service, original_topic, createdAt, replay_requested FROM billing.exhausted_event
    UNION ALL
    SELECT 'business' AS service, original_topic, createdAt, replay_requested FROM business.exhausted_event
    UNION ALL
    SELECT 'notifications' AS service, original_topic, createdAt, replay_requested FROM notifications.exhausted_event
    UNION ALL
    SELECT 'user' AS service, original_topic, createdAt, replay_requested FROM `user`.exhausted_event
  ), topic AS (
    SELECT
      service, original_topic, COUNT(createdAt) AS parked, SUM(replay_requested) AS requested,
      FLOOR(UNIX_TIMESTAMP(MIN(createdAt))) AS since
    FROM event GROUP BY service, original_topic
  )
  SELECT GROUP_CONCAT(
    CONCAT_WS(':', service, original_topic, parked, requested, since) ORDER BY service, original_topic
  ) AS events
  FROM topic;
END;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.replay_parked_events(
  IN p_operator VARCHAR(31), IN p_request INT UNSIGNED,
  IN p_service VARCHAR(16), IN p_topic VARCHAR(128), IN p_expected INT UNSIGNED
)
SQL SECURITY DEFINER
BEGIN
  DECLARE v_requested INT;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;

  IF p_service NOT IN ('appointments', 'authorization', 'billing', 'business', 'notifications', 'user') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The server doesn''t know this service. Nothing was changed.';
  END IF;

  SET TRANSACTION ISOLATION LEVEL READ COMMITTED;
  START TRANSACTION;
  EXECUTE IMMEDIATE CONCAT(
    'UPDATE `', p_service, '`.exhausted_event SET replay_requested = TRUE WHERE original_topic = ? AND NOT replay_requested'
  ) USING p_topic;
  SET v_requested = ROW_COUNT();
  IF v_requested = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'None of these events waits for a replay any more. Nothing was changed.';
  END IF;
  IF v_requested <> p_expected THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'The number of parked events changed since it was shown. Nothing was changed. Try again.';
  END IF;

  INSERT INTO operations.operation_record (operator, command, request_number, result)
  VALUES (p_operator, 'events replay', p_request, CONCAT(p_service, ' ', p_topic, ' requested for ', v_requested, ' events'));
  COMMIT;

  SELECT v_requested AS requested;
END;;

CREATE USER IF NOT EXISTS 'bookkme_cli'@'localhost' IDENTIFIED VIA unix_socket AS 'mysql' WITH MAX_USER_CONNECTIONS 5;;
ALTER USER 'bookkme_cli'@'localhost' IDENTIFIED VIA unix_socket AS 'mysql' WITH MAX_USER_CONNECTIONS 5;;
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'bookkme_cli'@'localhost';;
GRANT EXECUTE ON operations.* TO 'bookkme_cli'@'localhost';;

BEGIN NOT ATOMIC
  DECLARE CONTINUE HANDLER FOR 1133 BEGIN END;
  GRANT SELECT, SHOW VIEW, TRIGGER ON operations.* TO 'backup'@'%';
END;;

DELIMITER ;
