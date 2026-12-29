#!/usr/bin/env bash
set -euo pipefail

# 격리된 로컬 PostgreSQL에만 새 DB를 만든다. 기존 DB가 있으면 중단한다.
export PGHOST="${PGHOST:-127.0.0.1}"
export PGPORT="${PGPORT:-5432}"
export PGUSER="${PGUSER:-postgres}"
if [[ "$PGHOST" != "127.0.0.1" || "$PGUSER" != "postgres" || ! "$PGPORT" =~ ^[0-9]{1,5}$ ]]; then
  echo "로컬 PostgreSQL 검증 환경을 확인하세요." >&2
  exit 1
fi
: "${PGPASSWORD:?검증용 로컬 DB 비밀번호가 필요합니다.}"
database=bodeul_recovery_test
createdb "$database"
psql -X -v ON_ERROR_STOP=1 -d postgres <<'SQL'
do $$
begin
    if not exists (select from pg_roles where rolname = 'anon') then create role anon nologin; end if;
    if not exists (select from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
    if not exists (select from pg_roles where rolname = 'service_role') then create role service_role nologin; end if;
end;
$$;
SQL
for item in 001_database_access 002_database_access_hardening 004_retention_runtime; do
  psql -X -v ON_ERROR_STOP=1 -d "$database" -f "db/bootstrap/$item.sql"
done
export RECOVERY_TEST_DB_URL="jdbc:postgresql://127.0.0.1:${PGPORT}/${database}"
export RECOVERY_TEST_DB_PASSWORD="$PGPASSWORD"
MIGRATION_DB_JDBC_URL="${RECOVERY_TEST_DB_URL}?sslmode=disable" \
  MIGRATION_DB_USERNAME="$PGUSER" MIGRATION_DB_PASSWORD="$PGPASSWORD" \
  SPRING_FLYWAY_BASELINE_ON_MIGRATE=true SPRING_FLYWAY_BASELINE_VERSION=0 \
  ./gradlew migrateDatabase --console=plain
./gradlew test --tests '*EmailRecoveryPostgresTests' --rerun-tasks --console=plain
