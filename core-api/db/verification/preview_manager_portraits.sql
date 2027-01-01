begin;
set local role bodeul_migration;
do $$
begin
    perform set_config('qa.portrait_manager',gen_random_uuid()::text,true);
    perform set_config('qa.portrait_patient',gen_random_uuid()::text,true);
    insert into bodeul.app_users(id,firebase_uid,role,name,email)
    values (current_setting('qa.portrait_manager')::uuid,gen_random_uuid()::text,'MANAGER','사진 검사','manager-portrait@example.invalid'),
           (current_setting('qa.portrait_patient')::uuid,gen_random_uuid()::text,'PATIENT','조회 검사','patient-portrait@example.invalid');
end;
$$;
set local role bodeul_core_runtime;
do $$
declare
    m uuid := current_setting('qa.portrait_manager')::uuid;
    p uuid := current_setting('qa.portrait_patient')::uuid;
    image bytea := decode(repeat('16', 6272), 'hex');
begin
    if has_table_privilege(current_user,'bodeul.preview_manager_portraits','SELECT')
        or has_table_privilege(current_user,'bodeul.preview_manager_portraits','INSERT')
        or has_function_privilege('authenticated','bodeul.read_preview_manager_portrait(uuid,uuid,uuid,boolean)','EXECUTE')
        or has_function_privilege('bodeul_admin_runtime','bodeul.write_preview_manager_portrait(uuid,bigint,text,bytea)','EXECUTE')
    then raise exception '사진 직접 접근 권한 오류'; end if;
    if bodeul.write_preview_manager_portrait(p,0,'소개',image)
        or bodeul.write_preview_manager_portrait(m,0,'소개',decode('aa','hex'))
        or not bodeul.write_preview_manager_portrait(m,0,'소개',image)
    then raise exception '사진 생성 조건 오류'; end if;
    if bodeul.read_preview_manager_portrait(m,null,m,false) is distinct from image
        or bodeul.read_preview_manager_portrait(p,null,m,false) is not null
        or bodeul.read_preview_manager_portrait(p,gen_random_uuid(),m,true) is not null
        or bodeul.write_preview_manager_portrait(m,0,'오래된 소개',''::bytea)
    then raise exception '사진 접근 또는 버전 검사 오류'; end if;
    if not bodeul.write_preview_manager_portrait(m,1,'검사 후 제거',''::bytea) then
        raise exception '사진 삭제 실패';
    end if;
    if bodeul.read_preview_manager_portrait(m,null,m,false) is not null then raise exception '삭제한 사진 노출'; end if;
end;
$$;
rollback;
