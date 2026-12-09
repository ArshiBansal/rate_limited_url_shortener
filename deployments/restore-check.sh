#!/bin/sh
set -eu

backup="${1:?Usage: restore-check.sh /backups/shortener-YYYYMMDDTHHMMSSZ.dump}"
database="${2:-shortener_restore_check}"

if [ ! -r "$backup" ]; then
    echo "Backup file is not readable: $backup" >&2
    exit 1
fi

if ! createdb --maintenance-db=postgres "$database"; then
    echo "Restore verification could not create database: $database" >&2
    exit 1
fi

if ! pg_restore --exit-on-error --no-owner --dbname="$database" "$backup"; then
    echo "Restore verification could not restore archive into database: $database" >&2
    exit 1
fi

if ! link_count="$(psql --tuples-only --no-align --dbname="$database" -c "SELECT count(*) FROM short_links")"; then
    echo "Restore verification could not query short_links in database: $database" >&2
    exit 1
fi

echo "Restore verified in database: $database (short_links rows: $link_count)"
