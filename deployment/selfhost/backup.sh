#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"

docker compose exec -T database sh -c 'exec mariadb-dump -uroot -p"$MARIADB_ROOT_PASSWORD" --single-transaction --databases \
  authorization user business appointments notifications billing \
  user_short_retention business_short_retention appointments_short_retention notifications_short_retention'
