#!/bin/sh
set -eu

containers=$(timeout --kill-after=5 10 \
  docker ps --quiet --filter status=running --filter label=com.docker.swarm.service.name=monolith_monolith)
if [ -z "$containers" ]; then
  echo "The app isn't running on this server." >&2
  exit 1
fi
container=$(printf '%s\n' "$containers" | head -n 1)
variables=$(timeout --kill-after=5 10 \
  docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$container")
printf '%s\n' "$variables" | sed -n 's/^APPLICATION_BLIND_INDEX_KEY=//p'
