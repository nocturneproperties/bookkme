#!/usr/bin/python3 -I
import argparse
import hashlib
import os
import sys
from pathlib import Path

RELEASE_PATH = Path("/etc/bookk/release")


def own_digest():
    return hashlib.sha256(Path(__file__).read_bytes()).hexdigest()


def show_access(operator, level):
    print(f"operator={operator}")
    print(f"level={level}")
    print(f"release={RELEASE_PATH.read_text(encoding='ascii').strip()}")
    print(f"digest={own_digest()}")


def main():
    parser = argparse.ArgumentParser(description="Answer the operator whose SSH key started this program")
    parser.add_argument("--operator", required=True)
    parser.add_argument("--level", required=True, choices=["infrastructure", "operations"])
    arguments = parser.parse_args()

    if os.environ.get("SSH_ORIGINAL_COMMAND", "access") != "access":
        sys.exit("This login only runs bookkme's operations. Nothing was done.")
    show_access(arguments.operator, arguments.level)


if __name__ == "__main__":
    main()
