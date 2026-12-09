#!/bin/sh
set -eu

interval="${BACKUP_INTERVAL_SECONDS:-86400}"
case "$interval" in
    ''|*[!0-9]*) echo "Invalid BACKUP_INTERVAL_SECONDS" >&2; exit 1 ;;
esac
if [ "$interval" -lt 1 ]; then
    echo "Invalid BACKUP_INTERVAL_SECONDS" >&2
    exit 1
fi

if [ ! -r /backups/.last-success ]; then
    echo "No verified backup has completed yet" >&2
    exit 1
fi

last_success="$(cat /backups/.last-success)"
case "$last_success" in
    ''|*[!0-9]*) echo "Invalid verified-backup timestamp" >&2; exit 1 ;;
esac

now="$(date -u +%s)"
age="$((now - last_success))"
if [ "$age" -lt 0 ]; then
    age=0
fi
max_age="$((interval * 2 + 60))"
if [ "$age" -gt "$max_age" ]; then
    echo "Last verified backup is stale (${age}s old)" >&2
    exit 1
fi
