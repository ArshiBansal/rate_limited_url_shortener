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

link_count="$(psql --tuples-only --no-align --dbname="$database" -c "SELECT count(*) FROM short_links")"

echo "Restore verified in database: $database (short_links rows: $link_count)"
