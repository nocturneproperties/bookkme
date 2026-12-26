#!/usr/bin/env sh
set -e
unset DOCKER_HOST
export DOCKER_CONTEXT=default
IMAGE_LABEL=com.bookkme.dev=true
IMAGE_PLATFORM="linux/$(docker version --format '{{.Server.Arch}}')"
export NGINX_CONF=nginx-monolith.conf
docker compose -f environment-compose.yml up -d
docker compose -f environment-compose.yml up -d --wait database redis nginx
docker compose --profile kafka -f environment-compose.yml rm --stop --force kafka-ui kafka kafka-volume-init
cd ../..
#Sometimes gradle daemon cannot resolve docker from ENV, daemon restart helps
./gradlew --stop

VARIABLES=$(grep -v '^#' deployment/dev/service/monolith.env)
export $(echo "$VARIABLES" | xargs)
./gradlew publishImageToLocalRegistry --no-configuration-cache -Djib.from.platforms="$IMAGE_PLATFORM" -Djib.container.labels="$IMAGE_LABEL"

cd deployment/dev
docker compose -f monolith-compose.yml up -d
docker container prune --force --filter label=com.docker.compose.project=dev --filter label=com.docker.compose.project.working_dir="$PWD"
docker image prune --force --filter label="$IMAGE_LABEL"
