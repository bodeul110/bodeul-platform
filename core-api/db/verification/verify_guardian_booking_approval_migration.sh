#!/usr/bin/env bash
set -euo pipefail

export PGHOST="${PGHOST:-127.0.0.1}"
export PGPORT="${PGPORT:-5432}"
export PGUSER="${PGUSER:-postgres}"
export PGPASSWORD="${PGPASSWORD:-postgres}"
database="bodeul_guardian_booking_test"

# 기존·원격 DB에 테스트 데이터를 쓰지 않는다. 동명의 DB가 있으면 createdb에서 중단한다.
if [[ "$PGHOST" != "127.0.0.1" && "$PGHOST" != "localhost" ]]; then
    echo "로컬 격리 PostgreSQL에서만 실행할 수 있습니다." >&2
    exit 1
fi
createdb "$database"
psql --dbname postgres --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if not exists (select 1 from pg_roles where rolname = 'anon') then
        create role anon nologin;
    end if;
    if not exists (select 1 from pg_roles where rolname = 'authenticated') then
        create role authenticated nologin;
    end if;
    if not exists (select 1 from pg_roles where rolname = 'service_role') then
        create role service_role nologin;
    end if;
end;
$$;
SQL
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/bootstrap/001_database_access.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/bootstrap/002_database_access_hardening.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/bootstrap/004_retention_runtime.sql

export MIGRATION_DB_JDBC_URL="jdbc:postgresql://${PGHOST}:${PGPORT}/${database}?sslmode=disable"
export MIGRATION_DB_USERNAME="$PGUSER"
export MIGRATION_DB_PASSWORD="$PGPASSWORD"
SPRING_FLYWAY_BASELINE_ON_MIGRATE=true SPRING_FLYWAY_BASELINE_VERSION=0 \
    ./gradlew migrateDatabase --console=plain

export BOOKING_TEST_DB_URL="jdbc:postgresql://${PGHOST}:${PGPORT}/${database}"
export BOOKING_TEST_DB_USER="$PGUSER"
export BOOKING_TEST_DB_PASSWORD="$PGPASSWORD"
./gradlew guardianBookingApprovalPostgresTest --console=plain
node --test ../functions/postgres-tests/guardian-booking-retention.test.js

psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V46__remove_preview_member_choices.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V45__remove_patient_match_history.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V44__remove_companion_step_notes.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V43__remove_approved_guardian_preview.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/verification/preview_qualification_reviews.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V42__remove_preview_qualification_reviews.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/verification/preview_manager_portraits.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V41__remove_preview_manager_portraits.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/verification/preview_matching_gender.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V40__remove_preview_manager_matching_gender.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/verification/member_enrollment.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V39__remove_new_member_enrollment.sql

# 반납한 동행과 새 동행의 접근 범위, 결제 유지, 보관 자료 집계를 검사한다.
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/verification/manager_rematch.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V38__remove_appointment_cancellation_and_rematch.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.appointment_cancellations') is not null
            or to_regprocedure('bodeul.release_manager_match(uuid,uuid,bigint,text,text)') is not null
            or not exists (select 1 from pg_attribute where attrelid = 'bodeul.companion_sessions'::regclass
                            and attname = 'appointment_request_id' and attnotnull) then
        raise exception 'V38 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL

# 자기소개가 남은 경우의 거부는 통합 테스트에서 검증한다.
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V37__remove_preview_manager_profiles_and_filters.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.preview_manager_introductions') is not null
            or to_regprocedure('bodeul.read_preview_manager_profile(uuid,uuid,uuid)') is not null
            or to_regprocedure('bodeul.write_preview_manager_intro(uuid,bigint,text)') is not null
            or to_regprocedure('bodeul.filtered_preview_matches(uuid,text,integer,integer)') is not null
            or to_regclass('bodeul.appointment_care_details') is null then
        raise exception 'V37 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL

# 예약 부가 정보가 남은 경우의 거부는 통합 테스트에서, 비어 있는 경우의 제거는 여기서 검증한다.
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V36__remove_appointment_care_details_preview.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.appointment_care_details') is not null
            or to_regprocedure('bodeul.read_preview_care_details(uuid,uuid,bigint)') is not null
            or to_regprocedure('bodeul.write_preview_care_details(boolean,uuid,uuid,bigint,text,integer,integer,integer,text[],text)') is not null
            or to_regclass('bodeul.appointment_requests') is null
            or to_regprocedure('bodeul.claim_match_with_preview(uuid,uuid,bigint)') is null then
        raise exception 'V36 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL

# 전용 DB에 만든 합성 데이터만 비우고 빈 schema rollback을 검사한다. 실제 이력 삭제 절차가 아니다.
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
truncate bodeul.guardian_booking_approval_events, bodeul.guardian_booking_approvals;
truncate bodeul.guardian_booking_drafts;
truncate bodeul.retention_job_runs;
SQL
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V27__remove_guardian_booking_retention_counts.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V26__remove_guardian_booking_drafts.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.guardian_booking_drafts') is not null
            or to_regprocedure('bodeul.purge_expired_guardian_booking_drafts(timestamptz,integer)') is not null
            or to_regprocedure('bodeul.preview_expired_guardian_booking_drafts(timestamptz)') is not null
            or to_regclass('bodeul.guardian_booking_approvals') is null
            or to_regclass('bodeul.appointment_requests') is null then
        raise exception 'V26 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V25__remove_guardian_booking_approval_audit_index.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.ix_guardian_booking_approval_events_guardian') is not null
            or to_regclass('bodeul.guardian_booking_approvals') is null
            or to_regclass('bodeul.guardian_booking_approval_events') is null then
        raise exception 'V25 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL
psql --dbname "$database" --set ON_ERROR_STOP=1 --file db/rollback/V24__remove_guardian_booking_approvals.sql
psql --dbname "$database" --set ON_ERROR_STOP=1 <<'SQL'
do $$
begin
    if to_regclass('bodeul.guardian_booking_approvals') is not null
            or to_regclass('bodeul.guardian_booking_approval_events') is not null
            or to_regclass('bodeul.guardian_sharing_consents') is null
            or to_regclass('bodeul.appointment_requests') is null then
        raise exception 'V24 rollback의 객체 경계가 일치하지 않습니다.';
    end if;
end;
$$;
SQL
