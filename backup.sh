#!/usr/bin/env bash
# Daily database backup. Keeps 14 days. Copies on this same server do not survive losing the server.
# Local use: ENV_FILE=.env.local COMPOSE_FILE=docker-compose.local.yml ./backup.sh
set -euo pipefail
cd "$(dirname "$0")"

ENV_FILE="${ENV_FILE:-.env}"
PGUSER=$(grep '^POSTGRES_USER=' "$ENV_FILE" | cut -d= -f2-)
PGDB=$(grep '^POSTGRES_DB=' "$ENV_FILE" | cut -d= -f2-)

mkdir -p backups
file="backups/estate-$(date +%F-%H%M).sql.gz"

docker compose --env-file "$ENV_FILE" exec -T db pg_dump -U "$PGUSER" "$PGDB" | gzip > "$file"
test -s "$file"
find backups -name 'estate-*.sql.gz' -mtime +14 -delete
echo "Backup written to $file"
