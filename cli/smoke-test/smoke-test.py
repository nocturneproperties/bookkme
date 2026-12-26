import json
import os
import pty
import select
import subprocess
import sys
import tempfile
import time
from pathlib import Path

TIMEOUT_SECONDS = 30
FAKE_ANSIBLE_PLAYBOOK = f"""#!{sys.executable}
import json, os, signal, sys, time
from pathlib import Path
if sys.argv[1:] == ["--version"]:
    print("ansible-playbook [core 2.21.5]")
    sys.exit()
folder = Path.cwd()
Path(os.environ["HOME"], "run.json").write_text(json.dumps({{
    "folder": str(folder),
    "arguments": sys.argv[1:],
    "vault": (folder / "inventory/group_vars/all/vault.yml").read_text(),
    "vault password script runs": os.access(folder / "scripts/vault-pass.sh", os.X_OK),
    "folder mode": oct(folder.parent.stat().st_mode & 0o777),
    "embedded config": os.path.samefile(os.environ["ANSIBLE_CONFIG"], folder / "ansible.cfg"),
    "local setting": os.environ.get("ANSIBLE_INVENTORY"),
}}))
if "wait" in sys.argv:
    signal.signal(signal.SIGINT, lambda *_: sys.exit(130))
    print("WAITING", flush=True)
    time.sleep({TIMEOUT_SECONDS})
sys.exit(4)
"""
FAKE_ANSIBLE_GALAXY = """#!/bin/sh
echo '{"ansible.posix": {}, "community.docker": {}, "community.general": {}}'
"""
FAKE_CURL = """#!/bin/sh
case "$*" in
  *monolith/1.0.0/*) printf 'cli.minimumVersion=0.1.0\\n200' ;;
  *monolith/2.0.0/*) printf 'cli.minimumVersion=255.0.0\\n200' ;;
  *) printf '404: Not Found\\n404' ;;
esac
"""
FAKE_SSH = """#!/bin/sh
case "$*" in *slow.example*) echo CONNECTING >&2; exec sleep 30 ;; esac
printf 'operator=anna\\nlevel=operations\\nrelease=255.0.0\\ndigest=another\\n'
"""
FAKE_GH = """#!/bin/sh
case "$1 $2" in
  "api --paginate") echo bookkme-cli/0.1.0 ;;
  "release download") cd "$7" && echo "a newer bookkme" > "$9" && { sha256sum "$9" 2>/dev/null || shasum -a 256 "$9"; } > SHA256SUMS ;;
esac
"""
FAKE_UNAME = """#!/bin/sh
[ "$1" = -s ] && echo Linux || echo x86_64
"""
FAKE_GOST = """#!/bin/sh
[ "$1" = -V ] && { echo 'gost 3.3.3 (fake)'; exit; }
echo "PROXIES $*"
exec sleep 30
"""
FAKE_DOCKER = """#!/bin/sh
case "$*" in
  *com.bookkme.dev=true*--format*) printf 'c1\\tdatabase\\tUp 3 minutes\\n' ;;
  *" ps "*) echo container ;;
  *" inspect "*) echo APPLICATION_BLIND_INDEX_KEY=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8= ;;
  *bookkme_cli*) cat > /dev/null; printf 'account\\tstate\\thold\\tbusinesses\\n0f8fad5bd9cb469fa16570867728950e\\tactive\\t0\\t0\\n' ;;
  *) cat > /dev/null ;;
esac
"""


class Terminal:
    def __init__(self, binary, environment, *arguments):
        self.output = ""
        self.deadline = time.monotonic() + TIMEOUT_SECONDS
        self.pid, self.terminal = pty.fork()
        if self.pid == 0:
            os.execve(binary, [binary, *arguments], environment)

    def wait_for(self, text):
        seen = len(self.output)
        while text not in self.output[seen:]:
            if not self.read():
                sys.exit(f"the program ended before {text!r}, got:\n{self.output}")

    def read(self):
        remaining = self.deadline - time.monotonic()
        if remaining <= 0 or not select.select([self.terminal], [], [], remaining)[0]:
            sys.exit(f"timed out, got:\n{self.output}")
        try:
            chunk = os.read(self.terminal, 4096)
        except OSError:
            return False
        self.output += chunk.decode(errors="replace")
        return bool(chunk)

    def type(self, text):
        os.write(self.terminal, text.encode())

    def exit_code(self):
        while self.read():
            pass
        return os.waitstatus_to_exitcode(os.waitpid(self.pid, 0)[1])


def main():
    binary = os.path.abspath(sys.argv[1])
    home = Path(tempfile.mkdtemp())
    programs = home / "programs"
    programs.mkdir()
    fakes = {"ansible-playbook": FAKE_ANSIBLE_PLAYBOOK, "ansible-galaxy": FAKE_ANSIBLE_GALAXY, "curl": FAKE_CURL, "docker": FAKE_DOCKER, "gh": FAKE_GH, "gost": FAKE_GOST, "ssh": FAKE_SSH, "uname": FAKE_UNAME}
    for name, script in fakes.items():
        (programs / name).write_text(script)
        (programs / name).chmod(0o755)
    (home / ".bookkme").mkdir()
    (home / ".bookkme/vault.yml").write_text("the vault")
    environment = {"HOME": str(home), "PATH": f"{programs}:/usr/bin:/bin", "TERM": "xterm", "ANSIBLE_INVENTORY": "/tmp/hosts"}

    def run(*arguments):
        return subprocess.run([binary, *arguments], env=environment, capture_output=True, text=True, timeout=TIMEOUT_SECONDS)

    checks = {}
    version = run("--version")
    checks["it starts without Java and shows its version"] = version.returncode == 0 and version.stdout.startswith("bookkme ")

    refused = run("infra", "check")
    checks["a command without prod or dev is refused"] = (
        refused.returncode == 2 and "bookkme prod infra check" in refused.stderr and not (home / "run.json").exists()
    )

    check = run("prod", "infra", "check", "--tags", "nginx")
    result = json.loads((home / "run.json").read_text())
    folder = Path(result["folder"])
    checks["it returns Ansible's exit code"] = check.returncode == 4
    checks["it runs the embedded playbook in check mode"] = (
        result["arguments"] == ["playbooks/site.yml", "--check", "--diff", "--tags", "nginx"]
    )
    checks["it uses the operator's vault"] = result["vault"] == "the vault" and result["vault password script runs"]
    checks["only the operator can read the folder"] = result["folder mode"] == "0o700"
    checks["it ignores local Ansible settings"] = result["embedded config"] and result["local setting"] is None
    checks["the folder is gone afterwards"] = not folder.parent.exists()

    (home / "run.json").unlink()
    newer = run("prod", "deploy", "server", "2.0.0", "--check")
    unknown = run("prod", "deploy", "server", "3.0.0", "--check")
    checks["a server version that needs a newer bookkme is refused"] = (
        newer.returncode == 1 and "needs bookkme 255.0.0" in newer.stderr and not (home / "run.json").exists()
    )
    checks["an unknown server version is refused"] = unknown.returncode == 1 and "no server version 3.0.0" in unknown.stderr

    deploy = run("prod", "deploy", "server", "1.0.0", "--check")
    result = json.loads((home / "run.json").read_text())
    checks["a supported server version is checked"] = (
        deploy.returncode == 4
        and result["arguments"] == ["playbooks/deploy.yml", "--check", "--diff", "--extra-vars", "version=1.0.0"]
    )
    moment = run("prod", "backup", "drill", "--until", "yesterday")
    checks["a moment it can't read is refused"] = moment.returncode == 1 and "YYYY-MM-DD" in moment.stderr

    access = run("prod", "access", "check", "--server", "203.0.113.11")
    checks["a server set up by a newer bookkme is refused"] = access.returncode == 1 and "bookkme update 255.0.0" in access.stderr

    update = run("update")
    installed = home / ".local/bin/bookkme"
    checks["it updates itself with the embedded install script"] = (
        update.returncode == 0 and "Installed bookkme 0.1.0" in update.stdout and installed.read_text() == "a newer bookkme\n"
    )

    menu = Terminal(binary, environment, "prod")
    menu.wait_for("PRODUCTION")
    if "> " not in menu.output:
        menu.wait_for("> ")
    menu.type("infra check --tags wait\n")
    menu.wait_for("WAITING")
    menu.type("\x03")
    menu.wait_for("> ")
    folder = Path(json.loads((home / "run.json").read_text())["folder"])
    checks["Ctrl-C stops the run, removes the folder and returns to the menu"] = not folder.parent.exists()
    menu.type("access check --server slow.example\n")
    menu.wait_for("CONNECTING")
    menu.type("\x03")
    menu.wait_for("> ")
    checks["Ctrl-C while connecting to a server returns to the menu"] = "can't be reached" in menu.output
    menu.type("exit\n")
    checks["exit leaves the menu"] = menu.exit_code() == 0

    find = Terminal(binary, environment, "dev", "account", "find")
    find.wait_for("Email")
    find.type("someone@example.com\n")
    checks["an account is found by an email address that is never shown"] = (
        find.exit_code() == 0 and "0f8fad5b-d9cb-469f-a165-70867728950e" in find.output and "someone" not in find.output
    )

    status = run("dev", "status")
    checks["the dev status shows the containers and what can't be tested"] = (
        status.returncode == 0 and "Up 3 minutes" in status.stdout and "HTTP 404 on port 80" in status.stdout and "not tested without the API" in status.stdout
    )
    outside = subprocess.run([binary, "dev", "rollout"], env=environment, cwd=home, capture_output=True, text=True, timeout=TIMEOUT_SECONDS)
    checks["a rollout outside a checkout is refused"] = outside.returncode == 1 and "isn't inside a checkout" in outside.stderr

    proxy = Terminal(binary, environment, "dev", "proxy", "--phone", "192.168.1.16")
    proxy.wait_for("PROXIES")
    proxy.type("\x03")
    proxy.exit_code()
    checks["the proxies admit the phone and stop with Ctrl-C"] = ",192.168.1.16" in proxy.output

    for name, passed in checks.items():
        print(("ok    " if passed else "FAIL  ") + name)
    sys.exit(0 if all(checks.values()) else 1)


main()
