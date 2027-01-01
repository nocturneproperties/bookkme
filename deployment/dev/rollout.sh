#!/usr/bin/env sh
set -e
unset DOCKER_HOST
export DOCKER_CONTEXT=default
IMAGE_LABEL=com.bookkme.dev=true
IMAGE_PLATFORM="linux/$(docker version --format '{{.Server.Arch}}')"
export NGINX_CONF=nginx.conf
docker compose --profile kafka -f environment-compose.yml up -d
docker compose -f environment-compose.yml up -d --wait database redis nginx
cd ../..
#Sometimes gradle daemon cannot resolve docker from ENV, daemon restart helps
./gradlew --stop

build_service () {
  ./gradlew ":service:$1:microservice:publishImageToLocalRegistry" --no-configuration-cache -Djib.from.platforms="$IMAGE_PLATFORM" -Djib.container.labels="$IMAGE_LABEL"
}

start_service () {
  VARIABLES=$(grep -v '^#' "deployment/dev/service/$1.env")
  export $(echo "$VARIABLES" | xargs)
  build_service "$1"
}

start_service "auth"
start_service "user"
start_service "business"
start_service "appointments"
start_service "notifications"
start_service "billing"
build_service "debug"

cd deployment/dev
docker compose -f microservices-compose.yml up -d
docker container prune --force --filter label=com.docker.compose.project=dev --filter label=com.docker.compose.project.working_dir="$PWD"
docker image prune --force --filter label="$IMAGE_LABEL"
