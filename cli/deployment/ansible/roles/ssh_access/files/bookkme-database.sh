#!/bin/sh
set -eu

containers=$(timeout --kill-after=5 10 \
  docker ps --quiet --filter status=running --filter label=com.docker.swarm.service.name=monolith_database)
if [ "$(printf '%s' "$containers" | wc -w)" -ne 1 ]; then
  echo "The database isn't running on this server." >&2
  exit 1
fi
exec timeout --kill-after=5 60 \
  docker exec --interactive --user mysql "$containers" \
  mariadb --user=bookkme_cli --sandbox --batch operations
