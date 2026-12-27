#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."
readonly on_database_node="(swarm_labels | default({})).get('database') == 'true'"
report=$(ANSIBLE_LOAD_CALLBACK_PLUGINS=1 ANSIBLE_STDOUT_CALLBACK=ansible.builtin.json \
  ansible 'managers:workers' -m ansible.builtin.debug -a "msg={{ ansible_host if $on_database_node else '' }}")
address=$(printf '%s\n' "$report" | python3 -c 'import json, sys
hosts = json.load(sys.stdin)["plays"][0]["tasks"][0]["hosts"].values()
print("\n".join(host["msg"] for host in hosts if host.get("msg")))')
[[ $(printf '%s\n' "$address" | grep -c .) == 1 ]] || {
  printf 'ERROR Expected exactly one host labelled database: "true" in the inventory\n' >&2
  exit 1
}
printf '%s\n' "$address"
