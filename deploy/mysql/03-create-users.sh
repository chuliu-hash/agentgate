#!/usr/bin/env bash
set -euo pipefail

validate_username() {
    case "$1" in
        ''|*[!A-Za-z0-9_]*)
            echo "Database usernames may contain only letters, digits, and underscores" >&2
            exit 1
            ;;
    esac
}

sql_escape() {
    local value=${1//\\/\\\\}
    value=${value//\'/\'\'}
    printf '%s' "$value"
}

: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD is required}"
: "${MANAGEMENT_DB_USERNAME:?MANAGEMENT_DB_USERNAME is required}"
: "${MANAGEMENT_DB_PASSWORD:?MANAGEMENT_DB_PASSWORD is required}"
: "${OBSERVABILITY_DB_USERNAME:?OBSERVABILITY_DB_USERNAME is required}"
: "${OBSERVABILITY_DB_PASSWORD:?OBSERVABILITY_DB_PASSWORD is required}"

validate_username "$MANAGEMENT_DB_USERNAME"
validate_username "$OBSERVABILITY_DB_USERNAME"

management_password=$(sql_escape "$MANAGEMENT_DB_PASSWORD")
observability_password=$(sql_escape "$OBSERVABILITY_DB_PASSWORD")

mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE USER IF NOT EXISTS '${MANAGEMENT_DB_USERNAME}'@'%' IDENTIFIED BY '${management_password}';
ALTER USER '${MANAGEMENT_DB_USERNAME}'@'%' IDENTIFIED BY '${management_password}';
GRANT SELECT, INSERT, UPDATE, DELETE ON toolgate_management.* TO '${MANAGEMENT_DB_USERNAME}'@'%';

CREATE USER IF NOT EXISTS '${OBSERVABILITY_DB_USERNAME}'@'%' IDENTIFIED BY '${observability_password}';
ALTER USER '${OBSERVABILITY_DB_USERNAME}'@'%' IDENTIFIED BY '${observability_password}';
GRANT SELECT, INSERT, UPDATE, DELETE ON toolgate_observability.* TO '${OBSERVABILITY_DB_USERNAME}'@'%';
FLUSH PRIVILEGES;
SQL
