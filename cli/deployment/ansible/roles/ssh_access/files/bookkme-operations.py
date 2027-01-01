#!/usr/bin/python3 -I
import argparse
import base64
import hashlib
import hmac
import json
import os
import re
import shlex
import signal
import subprocess
import sys
from pathlib import Path

RELEASE_PATH = Path("/etc/bookk/release")
PROCEDURES_PATH = Path("/etc/bookk/procedures")
DATABASE_COMMAND = "sudo -n /usr/local/sbin/bookkme-database"
INDEX_KEY_COMMAND = "sudo -n /usr/local/sbin/bookkme-index-key"
LOGS_COMMAND = "sudo -n /usr/local/sbin/bookkme-logs"
MAX_LOG_ENTRIES = 5000
MAX_INPUT_BYTES = 8192
MIN_KEY_LENGTH_BYTES = 32
TIMED_OUT_EXIT_CODES = {124, 137, -signal.SIGKILL}
PLACEHOLDER_DOMAIN = "telegramundeliverable.org"
REFUSED_BY_PROCEDURE = re.compile(r"^ERROR 1644 \(45000\)[^:]*: (.+)$", re.MULTILINE)
ERROR_CODE = re.compile(r"^ERROR (\d+)", re.MULTILINE)
MISSING_PROCEDURE_CODES = {"1045", "1049", "1305", "1698"}
CONTROL_CHARACTERS = re.compile(r"[\x00-\x08\x0b-\x1f\x7f-\x9f]")


class Refused(Exception):
    pass


def number(minimum, maximum):
    def parse(text):
        if not re.fullmatch(r"[0-9]{1,10}", text) or not minimum <= int(text) <= maximum:
            raise Refused(f"A number from {minimum} to {maximum} is needed. Nothing was changed.")
        return str(int(text))

    return parse


def account_id(text):
    if not re.fullmatch(r"[0-9a-f]{32}", text):
        raise Refused("That isn't the id of an account. Nothing was changed.")
    return f"'{text}'"


def one_of(subject, *allowed):
    def parse(text):
        if text not in allowed:
            raise Refused(f"The server doesn't know this {subject}. Nothing was changed.")
        return f"'{text}'"

    return parse


def document_version(text):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,31}", text):
        raise Refused("That isn't the version of a document. Nothing was changed.")
    return f"'{text}'"


def page_address(text):
    if len(text) > 512 or not re.fullmatch(r"https://[A-Za-z0-9.-]+/[A-Za-z0-9._/-]+", text):
        raise Refused("That isn't the address of a page. Nothing was changed.")
    return f"'{text}'"


def change_text(text):
    if not text.strip() or len(text) > 400 or re.search(r"[\x00-\x1f\x7f-\x9f]", text):
        raise Refused("The notice needs what changed in English, Ukrainian and Polish, each in one line of at most "
                      "400 characters. Nothing was changed.")
    return f"_utf8mb4 X'{text.encode().hex()}'"


def flag_name(text):
    if not re.fullmatch(r"[a-z][a-z0-9_]{0,63}", text):
        raise Refused("That isn't the name of a feature flag. Nothing was changed.")
    return f"'{text}'"


def event_topic(text):
    if not re.fullmatch(r"[a-z][a-z0-9._-]{0,127}", text):
        raise Refused("That isn't the topic of an event. Nothing was changed.")
    return f"'{text}'"


def trace_id(text):
    if not re.fullmatch(r"[0-9a-f]{32}", text):
        raise Refused("That isn't the id of a trace.")
    return text


def email_address(text):
    email = text.strip().lower()
    name, _, domain = email.rpartition("@")
    if not name or not domain:
        raise Refused("That isn't an email address. Nothing was changed.")
    return email


def recoverable_address(text):
    email = email_address(text)
    domain = email.rpartition("@")[2]
    if domain == PLACEHOLDER_DOMAIN or domain.endswith("." + PLACEHOLDER_DOMAIN):
        raise Refused("A Telegram account without a real address can't be recovered by email. Nothing was changed.")
    return email


REQUEST_NUMBER = number(1, 999_999_999)
ACCOUNT_CHANGE = {"request": REQUEST_NUMBER, "email": email_address, "account": account_id}
LEGAL_VERSION = {
    "document": one_of("document", "PRIVACY_POLICY", "TERMS_OF_SERVICE", "DATA_PROCESSING_AGREEMENT"),
    "version": document_version,
}
EFFECTIVE_TIME = number(1, 4_102_444_799)
REQUESTS = {
    "account-find": ("find_account", {"email": email_address}),
    "account-hold": ("hold_account", ACCOUNT_CHANGE),
    "account-release": ("release_account", ACCOUNT_CHANGE),
    "account-erase": ("erase_account", ACCOUNT_CHANGE),
    "account-keep": ("keep_account", ACCOUNT_CHANGE),
    "account-erase-now": ("erase_account_now", {**ACCOUNT_CHANGE, "businesses": number(0, 999_999_999)}),
    "recovery-open": (
        "open_recovery",
        {"request": REQUEST_NUMBER, "email": recoverable_address, "account": account_id, "hours": number(1, 720)},
    ),
    "recovery-close": ("close_recovery", ACCOUNT_CHANGE),
    "recovery-count": ("count_waiting_recoveries", {}),
    "recovery-announce": ("announce_recovery", {"request": REQUEST_NUMBER, "expected": number(1, 999_999_999)}),
    "legal-check": ("check_legal_version", {**LEGAL_VERSION, "effective": EFFECTIVE_TIME}),
    "legal-publish": (
        "publish_legal_version",
        {"request": REQUEST_NUMBER, **LEGAL_VERSION, "url": page_address, "effective": EFFECTIVE_TIME},
    ),
    "legal-announcement": ("check_legal_announcement", LEGAL_VERSION),
    "legal-announce": (
        "announce_legal_version",
        {
            "request": REQUEST_NUMBER,
            **LEGAL_VERSION,
            "expected": number(1, 999_999_999),
            "change_en": change_text,
            "change_uk": change_text,
            "change_pl": change_text,
        },
    ),
    "flag-list": ("list_flags", {}),
    "flag-set": ("set_flag", {"request": REQUEST_NUMBER, "flag": flag_name, "enabled": number(0, 1)}),
    "events-list": ("list_parked_events", {}),
    "events-replay": (
        "replay_parked_events",
        {
            "request": REQUEST_NUMBER,
            "service": one_of("service", "appointments", "authorization", "billing", "business", "notifications", "user"),
            "topic": event_topic,
            "expected": number(1, 999_999_999),
        },
    ),
}


def digest_of(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def show_access(operator, level):
    procedures = PROCEDURES_PATH.read_text(encoding="ascii").strip() if PROCEDURES_PATH.exists() else "none"
    print(f"operator={operator}")
    print(f"level={level}")
    print(f"release={RELEASE_PATH.read_text(encoding='ascii').strip()}")
    print(f"digest={digest_of(Path(__file__))}")
    print(f"procedures={procedures}")


def read_fields(expected):
    text = sys.stdin.buffer.read(MAX_INPUT_BYTES + 1)
    if len(text) > MAX_INPUT_BYTES:
        raise Refused("The request is too long. Nothing was changed.")
    try:
        lines = text.decode("utf-8").splitlines()
    except UnicodeDecodeError:
        raise Refused("The request can't be read. Nothing was changed.") from None
    pairs = [line.partition("=")[::2] for line in lines]
    if sorted(name for name, _ in pairs) != sorted(expected):
        raise Refused("The request doesn't have the expected fields. Nothing was changed.")
    values = dict(pairs)
    return {name: parse(values[name]) for name, parse in expected.items()}


def email_index(key_command, email):
    result = subprocess.run(shlex.split(key_command), stdin=subprocess.DEVNULL, capture_output=True, text=True)
    if result.returncode != 0 or not result.stdout.strip():
        sys.exit("The key that finds an account by its email address can't be read, because the app isn't running on "
                 "this server, is older than 0.25.0 or Docker doesn't answer. Nothing was changed.")
    key = base64.b64decode(result.stdout.strip(), validate=True)
    if len(key) < MIN_KEY_LENGTH_BYTES:
        sys.exit("The server's index key is too short. Nothing was changed.")
    return "'" + base64.b64encode(hmac.new(key, email.encode(), hashlib.sha256).digest()).decode() + "'"


def call(database, procedure, values):
    result = subprocess.run(
        shlex.split(database), input=f"CALL {procedure}({', '.join(values)});\n", capture_output=True, text=True,
    )
    if result.returncode == 0:
        return result.stdout
    if result.returncode in TIMED_OUT_EXIT_CODES:
        sys.exit("The database stopped answering. Check what changed before trying again.")
    refused = REFUSED_BY_PROCEDURE.search(result.stderr)
    if refused:
        raise Refused(refused.group(1))
    code = ERROR_CODE.search(result.stderr)
    if not code:
        sys.exit("The database on this server gave no answer. Check what changed before trying again.")
    if code.group(1) in MISSING_PROCEDURE_CODES:
        sys.exit("The database isn't set up for these commands. Someone with the infrastructure level has to run "
                 "'bookkme prod infra apply --tags ssh'. Nothing was changed.")
    sys.exit(f"The database stopped with error {code.group(1)}. Check what changed before trying again.")


def show_trace(logs_command):
    trace = read_fields({"trace": trace_id})["trace"]
    result = subprocess.run(shlex.split(logs_command), input=f"{trace}\n", capture_output=True, text=True)
    if result.returncode != 0:
        raise Refused("The logs can't be read, because the monitoring isn't running or doesn't answer.")
    try:
        streams = json.loads(result.stdout)["data"]["result"]
        entries = [(int(time), entry) for stream in streams for time, entry in stream["values"]]
    except (KeyError, TypeError, ValueError):
        raise Refused("The logs gave an answer that can't be read.") from None
    entries.sort(key=lambda timed: timed[0])
    lines = [line for _, entry in entries for line in entry.rstrip("\n").split("\n")]
    for position, line in enumerate(lines, start=1):
        print(f"{position}={CONTROL_CHARACTERS.sub('', line)}")
    print(f"complete={'no' if len(entries) >= MAX_LOG_ENTRIES else 'yes'}")


def show_row(output):
    lines = output.splitlines()
    if len(lines) != 2:
        raise Refused("No account has this email address.")
    for name, value in zip(lines[0].split("\t"), lines[1].split("\t")):
        if value != "NULL":
            print(f"{name}={value}")


def answer(arguments, request):
    procedure, expected = REQUESTS[request]
    fields = read_fields(expected)
    if "email" in fields:
        fields["email"] = email_index(arguments.index_key, fields["email"])
    recorded = [f"'{arguments.operator}'"] if "request" in fields else []
    show_row(call(arguments.database, procedure, recorded + list(fields.values())))


def main():
    parser = argparse.ArgumentParser(description="Answer the operator whose SSH key started this program")
    parser.add_argument("--operator", required=True)
    parser.add_argument("--level", required=True, choices=["infrastructure", "operations"])
    parser.add_argument("--database", default=DATABASE_COMMAND)
    parser.add_argument("--index-key", default=INDEX_KEY_COMMAND)
    parser.add_argument("--logs", default=LOGS_COMMAND)
    arguments = parser.parse_args()
    if not re.fullmatch(r"[a-z][a-z0-9-]{0,30}", arguments.operator):
        sys.exit("The server's key list has an operator name that isn't valid.")

    request = os.environ.get("SSH_ORIGINAL_COMMAND", "access")
    if request == "access":
        show_access(arguments.operator, arguments.level)
    elif request in REQUESTS or request == "trace-logs":
        try:
            if request == "trace-logs":
                show_trace(arguments.logs)
            else:
                answer(arguments, request)
        except Refused as refused:
            print(f"refused={refused}")
    else:
        sys.exit("This login only runs bookkme's operations. Nothing was done.")


if __name__ == "__main__":
    main()
