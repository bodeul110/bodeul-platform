-- 직접 입력한 연락처는 연락용으로만 보관한다. 기존 휴대폰 번호 단독 검색에는 포함하지 않는다.
alter table bodeul.app_users add column if not exists signup_contact_phone text
    check (signup_contact_phone ~ '^0[0-9]{8,10}$');

-- 역할이 없는 가입자만 연결한다. 재요청이나 동시 요청으로 기존 프로필을 바꾸지 않는다.
create function bodeul.enroll_new_member(p_uid text, p_role text, p_name text, p_email text, p_phone text)
returns boolean language plpgsql security definer
set search_path = pg_catalog, pg_temp
as $$
begin
    if p_role is null or p_role not in ('PATIENT','GUARDIAN','MANAGER')
            or p_uid is null or p_uid !~ '^[a-zA-Z0-9_-]{1,128}$'
            or nullif(btrim(p_name),'') is null or length(p_name) > 80 or p_name ~ '[[:cntrl:]]'
            or p_email is null or p_email !~ '^[^@[:space:]]+@[^@[:space:]]+$' or length(p_email) > 254
            or p_phone is null or p_phone !~ '^0[0-9]{8,10}$' then
        return false;
    end if;
    insert into bodeul.app_users(firebase_uid, role, name, email, signup_contact_phone)
    values (p_uid, p_role, btrim(p_name), lower(p_email), p_phone)
    on conflict (firebase_uid) do nothing;
    return exists (select 1 from bodeul.app_users where firebase_uid = p_uid and role = p_role);
end;
$$;

revoke all on function bodeul.enroll_new_member(text,text,text,text,text)
    from public, anon, authenticated, service_role, bodeul_admin_runtime;
grant execute on function bodeul.enroll_new_member(text,text,text,text,text) to bodeul_core_runtime;
