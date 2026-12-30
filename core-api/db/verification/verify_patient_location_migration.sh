#!/usr/bin/env bash
set -euo pipefail

# 동명 DB가 있으면 중단한다. 기존 Supabase DB를 대상으로 사용할 수 없다.
export PGHOST=127.0.0.1 PGHOSTADDR=127.0.0.1 PGUSER=postgres PGPORT=5432
database=bodeul_patient_location_test
createdb "$database"
run() { psql -X -q -v ON_ERROR_STOP=1 -d "$database" "$@"; }
run <<'SQL'
do $$
begin
    if not exists (select from pg_roles where rolname = 'anon') then create role anon nologin; end if;
    if not exists (select from pg_roles where rolname = 'authenticated') then create role authenticated nologin; end if;
    if not exists (select from pg_roles where rolname = 'service_role') then create role service_role nologin; end if;
end;
$$;
SQL
for item in 001_database_access 002_database_access_hardening 004_retention_runtime; do
    run -f "db/bootstrap/$item.sql"
done
for file in $(ls src/main/resources/db/migration/V*.sql | sort -V); do
    run --single-transaction -c 'set role bodeul_migration; set search_path=bodeul;' -f "$file"
    if [[ "$file" == */V35__* ]]; then
        run -c "do \$\$ begin if exists (select from bodeul.guardian_sharing_consent_settings where location_sharing_enabled) then raise exception '기본 활성화 금지'; end if; end \$\$;"
        run -f db/rollback/V35__remove_patient_location_preview.sql
        run --single-transaction -c "set role bodeul_migration; set bodeul.patient_location_preview = 'on';" -f "$file"
        break
    fi
done
run -f db/verification/patient_location_preview.sql
