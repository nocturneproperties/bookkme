import os
import pty
import re
import sys
import time

SECRET = "hidden-answer-4711"
TIMEOUT_SECONDS = 60


def read_until(fd, output, text, deadline):
    while text not in output:
        if time.monotonic() > deadline:
            sys.exit(f"timed out waiting for {text!r}, got:\n{output}")
        try:
            chunk = os.read(fd, 4096)
        except OSError:
            chunk = b""
        if not chunk:
            sys.exit(f"the program ended before {text!r}, got:\n{output}")
        output += chunk.decode(errors="replace")
    return output


def read_rest(fd, output):
    while True:
        try:
            chunk = os.read(fd, 4096)
        except OSError:
            return output
        if not chunk:
            return output
        output += chunk.decode(errors="replace")


binary = os.path.abspath(sys.argv[1])
pid, fd = pty.fork()
if pid == 0:
    os.execv(binary, [binary, "graalvm-test"])

deadline = time.monotonic() + TIMEOUT_SECONDS
output = read_until(fd, "", "Name: ", deadline)
os.write(fd, b"operator\n")
output = read_until(fd, output, "Email (hidden): ", deadline)
time.sleep(0.3)
os.write(fd, SECRET.encode() + b"\n")
output = read_rest(fd, output)
exit_code = os.waitstatus_to_exitcode(os.waitpid(pid, 0)[1])
print(output)

checks = {
    "the program succeeded": exit_code == 0,
    "it read the answers": f"Read operator and {len(SECRET)} hidden characters" in output,
    "the hidden answer was not shown": SECRET not in output,
    "Ansible ran the playbook in check mode": re.search(r"changed=1\s.*failed=0", output) is not None,
}
for name, passed in checks.items():
    print(("ok    " if passed else "FAIL  ") + name)
sys.exit(0 if all(checks.values()) else 1)
