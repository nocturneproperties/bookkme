import os
import re
import signal
import subprocess
import sys
from pathlib import Path

PROC = Path("/proc")
SERVER_PROGRAMS = {"sshd", "sshd-session"}
ACCEPTED = re.compile(r"^Accepted (\S+) for (\S+) from \S+ port \d+ ssh2(?:: \S+ (SHA256:\S+))?")
SESSION = re.compile(r"/session-(\w+)\.scope$", re.MULTILINE)


def accepted_login(pid):
    messages = subprocess.run(
        ["journalctl", "--quiet", "--boot", "--output=cat", f"_PID={pid}", "_UID=0",
         "SYSLOG_IDENTIFIER=sshd", "SYSLOG_IDENTIFIER=sshd-session"],
        check=True, capture_output=True, text=True,
    ).stdout
    accepted = [match for match in map(ACCEPTED.match, messages.splitlines()) if match]
    if not accepted:
        return None
    method, user, fingerprint = accepted[-1].groups()
    return user, fingerprint if method == "publickey" else None


def parent_of(pid):
    status = (PROC / str(pid) / "status").read_text()
    return int(re.search(r"^PPid:\s+(\d+)$", status, re.MULTILINE).group(1))


def show_connected_key():
    pid = os.getpid()
    while pid > 1:
        login = accepted_login(pid)
        if login and login[1]:
            print(login[1])
            return
        pid = parent_of(pid)
    sys.exit("The SSH server's journal doesn't show which key opened this connection")


def listed_logins(key_files):
    listed = set()
    for user, path in key_files.items():
        keys = subprocess.run(["ssh-keygen", "-l", "-f", path], check=True, capture_output=True, text=True).stdout
        listed.update((user, line.split()[1]) for line in keys.splitlines())
    return listed


def server_processes():
    for folder in PROC.iterdir():
        try:
            if folder.name.isdigit() and (folder / "comm").read_text().strip() in SERVER_PROGRAMS:
                yield int(folder.name), SESSION.search((folder / "cgroup").read_text())
        except (FileNotFoundError, ProcessLookupError):
            continue


def end_session(session):
    subprocess.run(["loginctl", "kill-session", session, "--signal=SIGKILL"], capture_output=True)


def end_connection(pid):
    try:
        os.kill(pid, signal.SIGKILL)
    except ProcessLookupError:
        pass


def end_unlisted(key_files):
    listed = listed_logins(key_files)
    logins = {}
    for pid, session in server_processes():
        name = session.group(1) if session else None
        login = accepted_login(pid)
        if login or name:
            logins.setdefault(name or f"process {pid}", []).append((pid, name, login))
    for processes in logins.values():
        known = [login for _, _, login in processes if login]
        if known and all(login in listed for login in known):
            continue
        for pid, session, _ in processes:
            if session:
                end_session(session)
            end_connection(pid)
        user, fingerprint = known[0] if known else ("unknown", None)
        print(f"ended: {user} {fingerprint or 'without a known key'}")


def main():
    command, *key_files = sys.argv[1:]
    if command == "connected-key":
        show_connected_key()
    elif command == "end-unlisted":
        end_unlisted(dict(entry.split("=", 1) for entry in key_files))


if __name__ == "__main__":
    main()
