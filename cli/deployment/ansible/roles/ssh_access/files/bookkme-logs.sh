#!/bin/sh
set -eu

read -r trace || true
if ! printf '%s\n' "$trace" | grep -Eqx '[0-9a-f]{32}'; then
  echo "That isn't the id of a trace." >&2
  exit 1
fi

containers=$(timeout --kill-after=5 10 \
  docker ps --quiet --filter status=running --filter label=com.docker.swarm.service.name=monitoring_node-exporter)
if [ -z "$containers" ]; then
  echo "The monitoring isn't running on this server." >&2
  exit 1
fi
container=$(printf '%s\n' "$containers" | head -n 1)

app='%7Bstack%3D%22monolith%22%2Cservice%3D%22monolith%22%7D'
query="$app%20%7C%3D%20%22%5Btrace%3D$trace%20%22"
exec timeout --kill-after=5 60 docker exec "$container" \
  wget -qO- "http://loki:3100/loki/api/v1/query_range?query=$query&since=336h&limit=5000&direction=forward"
