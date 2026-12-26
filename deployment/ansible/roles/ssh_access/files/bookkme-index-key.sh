#!/bin/sh
set -eu

containers=$(timeout --kill-after=5 10 \
  docker ps --quiet --filter status=running --filter label=com.docker.swarm.service.name=monolith_monolith)
if [ -z "$containers" ]; then
  echo "The app isn't running on this server." >&2
  exit 1
fi
container=$(printf '%s\n' "$containers" | head -n 1)
exec timeout --kill-after=5 10 docker exec "$container" cat /run/secrets/blind_index_key
