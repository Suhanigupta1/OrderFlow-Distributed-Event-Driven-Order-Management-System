#!/bin/sh
set -eu
cd "$(dirname "$0")/.."

docker compose exec -T db sh -es <<'SH'
services="user product order inventory payment notification"
for source in $services; do
  variable="$(printf '%s' "$source" | tr '[:lower:]' '[:upper:]')_DB_PASSWORD"
  PGPASSWORD="$(printenv "$variable")"
  export PGPASSWORD
  for target in $services; do
    if result=$(psql -h localhost -U "${source}_app" -d "${target}_db" -Atc 'select 1' 2>&1); then
      if [ "$source" != "$target" ]; then
        echo "Unexpected access from $source to $target" >&2
        exit 1
      fi
    else
      case "$result" in
        *"permission denied for database"*) [ "$source" != "$target" ] || exit 1 ;;
        *) echo "$result" >&2; exit 1 ;;
      esac
    fi
  done
  echo "$source has access only to its own business database"
done
SH

for port in 8080 8081 8082 8083 8084 8085 8086; do
  attempts=0
  until curl -fs --max-time 5 "http://localhost:$port/actuator/health/readiness" | grep -q '"status":"UP"'; do
    attempts=$((attempts + 1))
    if [ "$attempts" -ge 90 ]; then
      echo "Readiness failed on port $port. Check docker compose logs." >&2
      exit 1
    fi
    sleep 2
  done
  echo "$port ready"
done
