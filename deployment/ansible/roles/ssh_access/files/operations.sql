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
GRANT SELECT, UPDATE (recovery_allowed_until, recovery_notice) ON `authorization`.authentication TO 'bookkme_operations'@'localhost';
GRANT SELECT ON `authorization`.account_deletion TO 'bookkme_operations'@'localhost';
GRANT INSERT ON operations.operation_record TO 'bookkme_operations'@'localhost';
GRANT EXECUTE ON operations.* TO 'bookkme_operations'@'localhost';

DELIMITER ;;

CREATE OR REPLACE DEFINER = 'bookkme_operations'@'localhost' PROCEDURE operations.find_account(IN p_email_index CHAR(44))
SQL SECURITY DEFINER
BEGIN
  SELECT
    LOWER(HEX(a.user_id)) AS account,
    CASE
      WHEN a.demo_expires_at IS NOT NULL THEN 'demo'
      WHEN d.auth_id IS NOT NULL THEN 'deletion scheduled'
      WHEN a.dormancy_stage > 0 THEN 'dormant'
      ELSE 'active'
    END AS state,
    FLOOR(UNIX_TIMESTAMP(d.deletes_at)) AS deletes_at,
    a.deletion_hold AS hold,
    IF(a.recovery_allowed_until > NOW(6), FLOOR(UNIX_TIMESTAMP(a.recovery_allowed_until)), NULL) AS recovery_until
  FROM `user`.profile p
  JOIN `authorization`.authentication a ON a.user_id = p.id
  LEFT JOIN `authorization`.account_deletion d ON d.auth_id = a.id
  WHERE p.email_index = p_email_index;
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

CREATE USER IF NOT EXISTS 'bookkme_cli'@'localhost' IDENTIFIED VIA unix_socket AS 'mysql' WITH MAX_USER_CONNECTIONS 5;;
ALTER USER 'bookkme_cli'@'localhost' IDENTIFIED VIA unix_socket AS 'mysql' WITH MAX_USER_CONNECTIONS 5;;
REVOKE ALL PRIVILEGES, GRANT OPTION FROM 'bookkme_cli'@'localhost';;
GRANT EXECUTE ON operations.* TO 'bookkme_cli'@'localhost';;

BEGIN NOT ATOMIC
  DECLARE CONTINUE HANDLER FOR 1133 BEGIN END;
  GRANT SELECT, SHOW VIEW, TRIGGER ON operations.* TO 'backup'@'%';
END;;

DELIMITER ;
