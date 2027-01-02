-- V42·V49 격리 검증. 원문이나 실제 식별자를 사용하지 않고 모든 변경을 취소한다.
begin;
set local plpgsql.check_asserts = on;
do $$
declare
    manager_a uuid := gen_random_uuid();
    manager_b uuid := gen_random_uuid();
    patient uuid := gen_random_uuid();
    reviewer uuid := gen_random_uuid();
    supervisor uuid := gen_random_uuid();
    developer uuid := gen_random_uuid();
    denied uuid;
    principal name;
    image bytea := decode(repeat('42', 32768), 'hex');
    replacement bytea := decode(repeat('73', 32768), 'hex');
    item_id uuid;
begin
    if current_database() <> 'bodeul_guardian_booking_test' then
        raise exception '격리 DB에서만 실행합니다.';
    end if;
    assert (select relrowsecurity from pg_class where oid = 'bodeul.preview_qualification_reviews'::regclass);
    foreach principal in array array['anon', 'authenticated', 'service_role', 'bodeul_core_runtime',
            'bodeul_admin_runtime', 'bodeul_retention_runtime'] loop
        assert not has_table_privilege(principal, 'bodeul.preview_qualification_reviews',
                'SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER');
        assert not has_function_privilege(principal, 'bodeul.require_preview_qualification_reviewer(uuid,uuid)', 'EXECUTE');
        assert has_function_privilege(principal, 'bodeul.submit_preview_badge(uuid,text,bigint,bytea)', 'EXECUTE')
                = (principal = 'bodeul_core_runtime');
        assert has_function_privilege(principal, 'bodeul.read_preview_badged_profile(uuid,uuid,uuid)', 'EXECUTE')
                = (principal = 'bodeul_core_runtime');
        assert has_function_privilege(principal, 'bodeul.read_preview_qualifications(uuid)', 'EXECUTE')
                = (principal = 'bodeul_core_runtime');
        assert has_function_privilege(principal, 'bodeul.write_preview_qualification(uuid,text,bigint,bytea)', 'EXECUTE')
                = (principal = 'bodeul_core_runtime');
        assert has_function_privilege(principal, 'bodeul.inspect_preview_qualification(uuid,uuid,text)', 'EXECUTE')
                = (principal = 'bodeul_admin_runtime');
        assert has_function_privilege(principal, 'bodeul.review_preview_qualification(uuid,uuid,text,bigint,text,text)', 'EXECUTE')
                = (principal = 'bodeul_admin_runtime');
    end loop;
    set local role bodeul_migration;
    insert into bodeul.app_users(id, firebase_uid, role) values
        (manager_a, gen_random_uuid()::text, 'MANAGER'), (manager_b, gen_random_uuid()::text, 'MANAGER'),
        (patient, gen_random_uuid()::text, 'PATIENT'), (reviewer, gen_random_uuid()::text, 'ADMIN'),
        (supervisor, gen_random_uuid()::text, 'ADMIN'), (developer, gen_random_uuid()::text, 'ADMIN');
    insert into bodeul.admin_role_assignments(admin_user_id, admin_role, grant_reason)
    values (reviewer, 'OPERATIONS', 'V42_TEST'), (supervisor, 'SUPER_ADMIN', 'V42_TEST'),
           (developer, 'DEVELOPER', 'V42_TEST');

    set local role bodeul_core_runtime;
    assert not exists (select from bodeul.read_preview_qualifications(manager_a));
    assert not bodeul.write_preview_qualification(patient, 'CARE', 0, image);
    assert not bodeul.write_preview_qualification(manager_a, 'OTHER', 0, image);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, null);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, ''::bytea);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, substring(image from 2));
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, image || image);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 1, image);
    assert not bodeul.submit_preview_badge(patient, 'CARE', 0, image);
    assert not bodeul.submit_preview_badge(manager_a, 'CARE', 0, ''::bytea);
    assert bodeul.submit_preview_badge(manager_a, 'CARE', 0, image);
    assert (select cardinality(badge_kinds) = 0 from bodeul.read_preview_badged_profile(manager_a, null, manager_a));
    assert bodeul.write_preview_qualification(manager_a, 'PRIVATE', 0, image);
    assert bodeul.write_preview_qualification(manager_a, 'DEMENTIA', 0, image);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, replacement);
    assert not bodeul.write_preview_qualification(manager_b, 'CARE', 1, replacement);
    assert not exists (select from bodeul.read_preview_qualifications(manager_b));
    assert (select count(*) = 3 from bodeul.read_preview_qualifications(manager_a)
            where status = 'PENDING' and version = 1 and pixels = image and updated_at is not null);

    set local role bodeul_admin_runtime;
    foreach denied in array array[developer, patient, manager_a] loop
        begin
            perform * from bodeul.inspect_preview_qualification(denied, manager_a, 'CARE');
            raise exception '권한 없는 검수 조회 허용';
        exception when insufficient_privilege then null;
        end;
        begin
            perform bodeul.review_preview_qualification(denied, manager_a, 'CARE', 1, 'APPROVED', 'CHECKED');
            raise exception '권한 없는 검수 변경 허용';
        exception when insufficient_privilege then null;
        end;
    end loop;
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'APPROVED', 'CHECKED');
    assert exists (select from bodeul.inspect_preview_qualification(reviewer, manager_a, 'CARE')
            where version = 1 and pixels = image);
    assert not bodeul.review_preview_qualification(supervisor, manager_a, 'CARE', 1, 'APPROVED', 'CHECKED');
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'APPROVED', 'WRONG_KIND');
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'REJECTED', 'FREE_TEXT');
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'REMOVED', 'CHECKED');
    assert bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'REJECTED', 'UNREADABLE');
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 1, 'APPROVED', 'CHECKED');
    assert not exists (select from bodeul.inspect_preview_qualification(reviewer, manager_a, 'CARE'));

    set local role bodeul_core_runtime;
    assert exists (select from bodeul.read_preview_qualifications(manager_a)
            where kind = 'CARE' and status = 'REJECTED' and version = 2 and pixels = image);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 1, replacement);
    assert (select cardinality(badge_kinds) = 0 from bodeul.read_preview_badged_profile(manager_a, null, manager_a));
    assert bodeul.submit_preview_badge(manager_a, 'CARE', 2, replacement);
    set local role bodeul_admin_runtime;
    assert not bodeul.review_preview_qualification(reviewer, manager_a, 'CARE', 3, 'APPROVED', 'CHECKED');
    assert exists (select from bodeul.inspect_preview_qualification(supervisor, manager_a, 'CARE')
            where version = 3 and pixels = replacement);
    assert bodeul.review_preview_qualification(supervisor, manager_a, 'CARE', 3, 'APPROVED', 'CHECKED');
    set local role bodeul_core_runtime;
    assert exists (select from bodeul.read_preview_qualifications(manager_a)
            where kind = 'CARE' and status = 'APPROVED' and version = 4 and pixels = replacement);
    assert (select badge_kinds = array['CARE'] from bodeul.read_preview_badged_profile(manager_a, null, manager_a));
    assert not exists (select from bodeul.read_preview_badged_profile(manager_b, null, manager_a));
    assert not exists (select from bodeul.read_preview_badged_profile(patient, gen_random_uuid(), manager_a));
    assert not bodeul.submit_preview_badge(manager_a, 'CARE', 3, image);
    assert bodeul.write_preview_qualification(manager_a, 'CARE', 4, ''::bytea);
    assert (select cardinality(badge_kinds) = 0 from bodeul.read_preview_badged_profile(manager_a, null, manager_a));
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 5, ''::bytea);
    assert not bodeul.write_preview_qualification(manager_a, 'CARE', 0, image);
    assert exists (select from bodeul.read_preview_qualifications(manager_a)
            where kind = 'CARE' and status = 'REMOVED' and version = 5 and pixels = ''::bytea);
    assert (select count(*) = 2 from bodeul.read_preview_qualifications(manager_a)
            where kind <> 'CARE' and status = 'PENDING' and version = 1);
    set local role bodeul_migration;
    select id into strict item_id from bodeul.preview_qualification_reviews
        where manager_user_id = manager_a and kind = 'CARE' and pixels is null;
    assert (select count(*) = 4 from bodeul.admin_access_audits where resource_type = 'PREVIEW_QUALIFICATION'
        and resource_id = item_id::text and reason in ('PREVIEW_CHECK', 'UNREADABLE', 'CHECKED')
        and metadata - 'kind' - 'version' - 'status' = '{}'::jsonb);
    update bodeul.admin_role_assignments set revoked_at = clock_timestamp(), revoked_by_admin_user_id = supervisor
        where admin_user_id = reviewer;
    set local role bodeul_admin_runtime;
    begin
        perform * from bodeul.inspect_preview_qualification(reviewer, manager_a, 'PRIVATE');
        raise exception '회수된 관리자 권한 허용';
    exception when insufficient_privilege then null;
    end;
    set local role bodeul_core_runtime;
    assert bodeul.write_preview_qualification(manager_a, 'CARE', 5, image);
    assert exists (select from bodeul.read_preview_qualifications(manager_a)
            where kind = 'CARE' and status = 'PENDING' and version = 6);
    -- 이전 검수본에서 선택한 공개 여부는 새로 올린 비공개 서류에 전파되지 않는다.
    set local role bodeul_admin_runtime;
    assert exists (select from bodeul.inspect_preview_qualification(supervisor, manager_a, 'CARE'));
    assert bodeul.review_preview_qualification(supervisor, manager_a, 'CARE', 6, 'APPROVED', 'CHECKED');
    set local role bodeul_core_runtime;
    assert (select cardinality(badge_kinds) = 0 from bodeul.read_preview_badged_profile(manager_a, null, manager_a));
end;
$$;
rollback;
