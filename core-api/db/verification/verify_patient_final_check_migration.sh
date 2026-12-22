#!/usr/bin/env bash
set -euo pipefail

export PGHOST=127.0.0.1
export PGHOSTADDR=127.0.0.1
export PGPORT="${PGPORT:-5432}"
export PGUSER=postgres
database=bodeul_finalcheck_test
rollback=db/rollback/V29__remove_companion_final_checks.sql

# CI의 새 격리 DB만 사용한다. 동명 DB가 이미 있으면 건드리지 않고 중단한다.
createdb "$database"
psql_test() { psql -X --dbname "$database" --set ON_ERROR_STOP=1 "$@"; }
psql_test <<'SQL'
do $$
begin
    if not exists (select from pg_roles where rolname = 'anon') then create role anon nologin; end if;
    if not exists (select from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
    if not exists (select from pg_roles where rolname = 'service_role') then create role service_role nologin; end if;
end $$;
SQL
psql_test --file db/bootstrap/001_database_access.sql
psql_test --file db/bootstrap/002_database_access_hardening.sql
psql_test --file db/bootstrap/004_retention_runtime.sql

export FINAL_CHECK_TEST_DB_URL="jdbc:postgresql://${PGHOST}:${PGPORT}/${database}"
export FINAL_CHECK_TEST_DB_PASSWORD="$PGPASSWORD"
export MIGRATION_DB_JDBC_URL="${FINAL_CHECK_TEST_DB_URL}?sslmode=disable"
export MIGRATION_DB_USERNAME="$PGUSER"
export MIGRATION_DB_PASSWORD="$PGPASSWORD"
SPRING_FLYWAY_BASELINE_ON_MIGRATE=true SPRING_FLYWAY_BASELINE_VERSION=0 \
    ./gradlew migrateDatabase --console=plain
./gradlew patientFinalCheckPostgresTest --console=plain
node --test ../functions/postgres-tests/final-check-retention.test.js

# 실행 도중과 집계 기록이 있는 경우 모두 롤백하지 않는다.
expect_blocked() {
    if result=$(psql_test --file "$rollback" 2>&1) || [[ "$result" != *"최종 확인 데이터가 있어 롤백하지 않습니다."* ]]; then
        echo "V29 롤백이 예상대로 차단되지 않았습니다." >&2
        exit 1
    fi
}
psql_test -c "select bodeul.begin_retention_job('DRY_RUN',now(),now())"
expect_blocked
psql_test -c "update bodeul.retention_job_runs set status='COMPLETED', finished_at=now(), final_check_candidates=0"
expect_blocked

# 이 스크립트에서 생성한 테스트 이력만 비운 뒤 빈 테이블에서 이전 구조를 확인한다.
psql_test -c "delete from bodeul.retention_job_runs where mode='DRY_RUN' and final_check_candidates=0"
psql_test --file "$rollback"
psql_test <<'SQL'
do $$
begin
    if to_regclass('bodeul.companion_final_checks') is not null
            or to_regprocedure('bodeul.process_expired_final_checks(uuid,boolean,integer)') is not null
            or exists (select from information_schema.columns where table_schema='bodeul'
                and table_name='retention_job_runs' and column_name in ('final_check_candidates','final_checks_purged'))
            or to_regclass('bodeul.voice_report_drafts') is null
            or to_regclass('bodeul.companion_sessions') is null
            or to_regclass('bodeul.session_reports') is null then
        raise exception 'V29 롤백 이후 동행·리포트·음성 초안 구조를 확인해 주세요.';
    end if;
end $$;
SQL
