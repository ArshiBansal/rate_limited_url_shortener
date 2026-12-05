#!/bin/sh
set -eu

interval="${BACKUP_INTERVAL_SECONDS:-86400}"
retention="${BACKUP_RETENTION_DAYS:-14}"
case "$interval:$retention" in
    *[!0-9:]*|:*|*:) echo "Backup interval and retention must be positive integers" >&2; exit 1 ;;
esac
if [ "$interval" -lt 1 ] || [ "$retention" -lt 1 ]; then
    echo "Backup interval and retention must be positive integers" >&2
    exit 1
fi

while true; do
    backup="/backups/shortener-$(date -u +%Y%m%dT%H%M%SZ).dump"
    if pg_dump --format=custom --file="$backup"; then
        pg_restore --list "$backup" >/dev/null
        find /backups -type f -name 'shortener-*.dump' -mtime "+$retention" -delete
        echo "Verified PostgreSQL backup: $backup"
    else
        rm -f "$backup"
        echo "PostgreSQL backup failed" >&2
        exit 1
    fi
    sleep "$interval"
done
