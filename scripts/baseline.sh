#!/usr/bin/env bash
# Fluxo de baseline do FD 4.1 (usa o Postgres do docker compose):
#   1. save     : guarda o estado inicializado (dados, parâmetros, data de referência, processamento) em .baseline/baseline.dump
#   2. (testes) : execute os testes/AT numa cópia ou mude parâmetros à vontade
#   3. restore  : repõe exatamente o estado guardado (a aplicação é parada e reiniciada)
#   4. verify   : compara contagens por tabela entre a base atual e a baseline guardada
# Uso: scripts/baseline.sh save|restore|verify
set -euo pipefail
cd "$(dirname "$0")/.."
DUMP=".baseline/baseline.dump"
# Independente do ficheiro compose: usa o container Postgres em execução (override: DB_CONTAINER, APP_CONTAINER).
D="docker"; docker info >/dev/null 2>&1 || D="sudo docker"
DB_CONTAINER="${DB_CONTAINER:-$($D ps --format '{{.Names}} {{.Image}}' | awk '$2 ~ /^postgres/ {print $1; exit}')}"
[ -n "$DB_CONTAINER" ] || { echo "Nenhum container Postgres em execução." >&2; exit 1; }
APP_CONTAINER="${APP_CONTAINER:-$($D ps -a --format '{{.Names}}' | grep -E 'app|api' | grep -v -E 'db|postgres' | head -1)}"
USER="${PGUSER:-$($D exec "$DB_CONTAINER" printenv POSTGRES_USER)}"
DB="${PGDATABASE:-$($D exec "$DB_CONTAINER" printenv POSTGRES_DB)}"
psql_() { $D exec -i "$DB_CONTAINER" psql -U "$USER" -d "${1:-$DB}" -v ON_ERROR_STOP=1 -At "${@:2}"; }

counts() {  # contagem de linhas por tabela, ordenada (exclui o histórico do Flyway)
  psql_ "$DB" -c "select string_agg(format('select %L, count(*) from %I', tablename, tablename), ' union all ' order by tablename) from pg_tables where schemaname='public' and tablename <> 'flyway_schema_history'" \
    | xargs -0 -I{} $D exec -i "$DB_CONTAINER" psql -U "$USER" -d "$DB" -At -c "{} order by 1"
}

case "${1:-}" in
  save)
    mkdir -p .baseline
    $D exec -i "$DB_CONTAINER" pg_dump -U "$USER" -Fc "$DB" > "$DUMP"
    counts > .baseline/counts.txt
    echo "Baseline guardada: $DUMP ($(du -h "$DUMP" | cut -f1)), $(wc -l < .baseline/counts.txt) tabelas."
    ;;
  restore)
    [ -f "$DUMP" ] || { echo "Sem baseline: corra primeiro '$0 save'." >&2; exit 1; }
    [ -n "$APP_CONTAINER" ] && $D stop "$APP_CONTAINER" >/dev/null 2>&1 || true
    psql_ postgres -c "drop database if exists $DB with (force)" -c "create database $DB owner $USER"
    $D exec -i "$DB_CONTAINER" pg_restore -U "$USER" -d "$DB" --no-owner < "$DUMP"
    [ -n "$APP_CONTAINER" ] && $D start "$APP_CONTAINER" >/dev/null 2>&1 || true
    echo "Baseline restaurada."
    ;;
  verify)
    [ -f .baseline/counts.txt ] || { echo "Sem baseline: corra primeiro '$0 save'." >&2; exit 1; }
    counts > .baseline/counts.now
    if diff -u .baseline/counts.txt .baseline/counts.now; then echo "OK: a base coincide com a baseline."; else echo "DIFERENTE da baseline." >&2; exit 2; fi
    ;;
  *) echo "Uso: $0 save|restore|verify" >&2; exit 1 ;;
esac
