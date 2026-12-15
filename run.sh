#!/usr/bin/env bash
# run.sh - local runner for Linux/macOS
# Usage: ./run.sh [--seed] [--port PORT] [--skip-compile] [--no-browser]

set -euo pipefail

DEFAULT_PORT=8050
SEED=false
SKIP_COMPILE=false
NO_BROWSER=false
PORT="$DEFAULT_PORT"

while [[ $# -gt 0 ]]; do
    case $1 in
        --seed) SEED=true; shift ;;
        --port) PORT="$2"; shift 2 ;;
        --skip-compile) SKIP_COMPILE=true; shift ;;
        --no-browser) NO_BROWSER=true; shift ;;
        *) echo "Unknown option: $1"; exit 1 ;;
    esac
done

ROOT="$(cd "$(dirname "$0")" && pwd)"

# Load .env
if [[ -f "$ROOT/.env" ]]; then
    set -a
    source "$ROOT/.env"
    set +a
fi

# Fix DB_URL if it points to Docker host
if [[ "${DB_URL:-}" == *"postgres:5432"* ]] && [[ ! -f /.dockerenv ]]; then
    echo "[warn] DB_URL points to the Docker host 'postgres'; using localhost instead"
    export DB_URL="${DB_URL/postgres:5432/localhost:5432}"
    echo "[info] Fixed DB_URL: $DB_URL"
fi

# Check required tools
for cmd in java mvn; do
    if ! command -v "$cmd" &>/dev/null; then
        echo "[error] '$cmd' not found on PATH" >&2
        exit 1
    fi
done

# Check PostgreSQL
if [[ -n "${DB_URL:-}" ]]; then
    host=$(echo "$DB_URL" | sed -E 's|jdbc:postgresql://([^:/]+).*|\1|')
    port=$(echo "$DB_URL" | sed -E 's|.*:([0-9]+)/.*|\1|')
    if [[ "$host" == "$DB_URL" ]]; then host="localhost"; fi
    if [[ "$port" == "$DB_URL" ]]; then port="5432"; fi
    if ! timeout 3 bash -c "cat < /dev/null > /dev/tcp/$host/$port" 2>/dev/null; then
        echo "[error] PostgreSQL not reachable at $host:$port" >&2
        exit 1
    fi
    echo "[ok] PostgreSQL reachable at $host:$port"
fi

# Ask for secrets if missing
for var in DB_PASSWORD APP_ADMIN_PASSWORD_HASH; do
    if [[ -z "${!var:-}" ]]; then
        if [[ -t 0 ]]; then
            read -s -p "Enter $var: " val
            echo
            export "$var"="$val"
        else
            echo "[error] $var not set" >&2
            exit 1
        fi
    fi
done

export DB_URL="${DB_URL:-jdbc:postgresql://localhost:5432/gstdb}"
export DB_USER="${DB_USER:-postgres}"
export APP_ADMIN_USERNAME="${APP_ADMIN_USERNAME:-admin}"
[[ "$SEED" == true ]] && export APP_SEED=true

# Compile
if [[ "$SKIP_COMPILE" == false ]]; then
    echo "[step] mvn -q compile -Dmaven.test.skip=true"
    mvn -q compile -Dmaven.test.skip=true
fi

# Run
echo "[step] mvn spring-boot:run -Dspring-boot.run.arguments=--server.port=$PORT -Dmaven.test.skip=true"
exec mvn spring-boot:run -Dspring-boot.run.arguments=--server.port="$PORT" -Dmaven.test.skip=true