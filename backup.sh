#!/usr/bin/env bash
# Daily database backup. Keeps 14 days. Copies on this same server do not survive losing the server.
set -euo pipefail
cd "$(dirname "$0")"

PGUSER=$(grep '^POSTGRES_USER=' .env | cut -d= -f2-)
PGDB=$(grep '^POSTGRES_DB=' .env | cut -d= -f2-)

mkdir -p backups
file="backups/estate-$(date +%F-%H%M).sql.gz"

docker compose exec -T db pg_dump -U "$PGUSER" "$PGDB" | gzip > "$file"
test -s "$file"
find backups -name 'estate-*.sql.gz' -mtime +14 -delete
echo "Backup written to $file"
