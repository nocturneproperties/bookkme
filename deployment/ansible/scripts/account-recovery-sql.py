#!/usr/bin/env python3
import argparse
import base64
import hashlib
import hmac
import os
import re
import sys

KEY_VARIABLE = "APPLICATION_BLIND_INDEX_KEY"
VAULT_KEY = "vault_blind_index_key"
MIN_KEY_LENGTH_BYTES = 32
PLACEHOLDER_DOMAIN = "telegramundeliverable.org"

SQL = """-- 1. Check the account. No row means no account has this address.
SELECT LOWER(HEX(a.user_id)) AS user_id, a.created_at, a.last_active_at, a.recovery_allowed_until, a.demo_expires_at
FROM authorization.authentication a JOIN user.profile p ON p.id = a.user_id
WHERE p.email_index = '{index}';

-- 2. Open recovery for {hours} hours. It closes by itself once used.
UPDATE authorization.authentication a JOIN user.profile p ON p.id = a.user_id
SET a.recovery_allowed_until = NOW(6) + INTERVAL {hours} HOUR
WHERE p.email_index = '{index}' AND a.demo_expires_at IS NULL;

-- To close it early:
UPDATE authorization.authentication a JOIN user.profile p ON p.id = a.user_id
SET a.recovery_allowed_until = NULL, a.recovery_notice = 'DONE'
WHERE p.email_index = '{index}';"""


def key_from_vault(text):
    match = re.search(rf"^{VAULT_KEY}:\s*(?:!unsafe\s+)?[\"']?([A-Za-z0-9+/=]+)[\"']?\s*$", text, re.MULTILINE)
    return match.group(1) if match else None


def read_key():
    encoded = os.environ.get(KEY_VARIABLE) or key_from_vault("" if sys.stdin.isatty() else sys.stdin.read())
    if not encoded:
        sys.exit(f"No key: pipe the decrypted vault in, or set {KEY_VARIABLE}")
    key = base64.b64decode(encoded, validate=True)
    if len(key) < MIN_KEY_LENGTH_BYTES:
        sys.exit(f"The key must be at least {MIN_KEY_LENGTH_BYTES} bytes, not {len(key)}")
    return key


def ask_email():
    with open("/dev/tty", "r+b", buffering=0) as terminal:
        terminal.write(b"Email address of the account: ")
        return terminal.readline().decode()


def normalized(email):
    email = email.strip().lower()
    domain = email.rpartition("@")[2]
    if not domain or domain == email:
        sys.exit("That is not an email address")
    if domain == PLACEHOLDER_DOMAIN or domain.endswith("." + PLACEHOLDER_DOMAIN):
        sys.exit("A Telegram account without a real address can't be recovered by email")
    return email


def email_index(key, email):
    return base64.b64encode(hmac.new(key, email.encode(), hashlib.sha256).digest()).decode()


def main():
    parser = argparse.ArgumentParser(description="Print the SQL that opens account recovery for the account with an email address.")
    parser.add_argument("--hours", type=int, default=48, help="how long recovery stays open")
    args = parser.parse_args()
    if not 1 <= args.hours <= 720:
        sys.exit("Recovery can be opened for 1 to 720 hours")

    key = read_key()
    print(SQL.format(index=email_index(key, normalized(ask_email())), hours=args.hours))


if __name__ == "__main__":
    main()
