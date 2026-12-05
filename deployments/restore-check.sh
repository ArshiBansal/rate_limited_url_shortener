#!/bin/sh
set -eu

backup="${1:?Usage: restore-check.sh /backups/shortener-YYYYMMDDTHHMMSSZ.dump}"
database="${2:-shortener_restore_check}"

if [ ! -r "$backup" ]; then
    echo "Backup file is not readable: $backup" >&2
    exit 1
fi

createdb --maintenance-db=postgres "$database"
pg_restore --exit-on-error --no-owner --dbname="$database" "$backup"

links="$(psql --tuples-only --no-align --dbname="$database" \
    -c "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = 'short_links'")"
if [ "$links" != "1" ]; then
    echo "Restore verification failed: short_links table is missing" >&2
    exit 1
fi

echo "Restore verified in database: $database"
