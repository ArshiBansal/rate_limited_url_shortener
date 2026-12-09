#!/bin/sh
set -eu

interval="${BACKUP_INTERVAL_SECONDS:-86400}"
retention="${BACKUP_RETENTION_DAYS:-7}"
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
        if ! pg_restore --list "$backup" >/dev/null; then
            rm -f "$backup"
            echo "PostgreSQL backup archive verification failed" >&2
            exit 1
        fi
        verify_database="backup_verify_$$"
        if sh /usr/local/bin/restore-check.sh "$backup" "$verify_database"; then
            dropdb --if-exists --maintenance-db=postgres "$verify_database"
        else
            dropdb --if-exists --maintenance-db=postgres "$verify_database"
            rm -f "$backup"
            echo "PostgreSQL backup restore verification failed" >&2
            exit 1
        fi
        find /backups -type f -name 'shortener-*.dump' -mmin "+$((retention * 1440))" -delete
        date -u +%s > /backups/.last-success.tmp
        mv /backups/.last-success.tmp /backups/.last-success
        echo "Verified PostgreSQL backup: $backup"
    else
        rm -f "$backup"
        echo "PostgreSQL backup failed" >&2
        exit 1
    fi
    sleep "$interval"
done
