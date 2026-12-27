UPDATE authorization.authentication
SET recovery_notice = 'REQUESTED'
WHERE recovery_notice = 'WAITING' AND recovery_allowed_until IS NOT NULL AND demo_expires_at IS NULL;
