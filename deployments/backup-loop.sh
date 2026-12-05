#!/bin/sh
set -eu

while true; do
    backup="/backups/shortener-$(date -u +%Y%m%dT%H%M%SZ).dump"
    if pg_dump --format=custom --file="$backup"; then
        pg_restore --list "$backup" >/dev/null
        find /backups -type f -name 'shortener-*.dump' -mtime "+${BACKUP_RETENTION_DAYS:-14}" -delete
        echo "Verified PostgreSQL backup: $backup"
    else
        rm -f "$backup"
        echo "PostgreSQL backup failed" >&2
        exit 1
    fi
    sleep "${BACKUP_INTERVAL_SECONDS:-86400}"
done
