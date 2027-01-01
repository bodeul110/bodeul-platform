begin;
set local role bodeul_core_runtime;
do $$
declare
    uid text := gen_random_uuid()::text;
begin
    if has_table_privilege(current_user,'bodeul.app_users','INSERT')
        or has_function_privilege('authenticated','bodeul.enroll_new_member(text,text,text,text,text)','EXECUTE')
        or has_function_privilege('anon','bodeul.enroll_new_member(text,text,text,text,text)','EXECUTE')
        or has_function_privilege('bodeul_admin_runtime','bodeul.enroll_new_member(text,text,text,text,text)','EXECUTE')
    then raise exception '신규 가입 권한이 과도합니다.'; end if;

    if bodeul.enroll_new_member(uid,'ADMIN','등록','qa@example.invalid','01033334444')
        or bodeul.enroll_new_member(uid,'PATIENT','','qa@example.invalid','01033334444')
        or bodeul.enroll_new_member(uid,'PATIENT','첫이름','qa@example.invalid','9')
        or not bodeul.enroll_new_member(uid,'PATIENT','첫이름','qa@example.invalid','01011112222')
        or not bodeul.enroll_new_member(uid,'PATIENT','다른이름','other@example.invalid','01033334444')
        or bodeul.enroll_new_member(uid,'MANAGER','다른이름','other@example.invalid','01033334444')
        or not bodeul.enroll_new_member(gen_random_uuid()::text,'GUARDIAN','보호자','g@example.invalid','01033334444')
        or not bodeul.enroll_new_member(gen_random_uuid()::text,'MANAGER','매니저','m@example.invalid','01033334444')
    then raise exception '가입·중복 등록·역할 변경 차단 오류'; end if;

    if not exists (select 1 from bodeul.app_users where firebase_uid = uid and role = 'PATIENT'
        and name = '첫이름' and email = 'qa@example.invalid' and phone = '' and signup_contact_phone = '01011112222')
    then raise exception '중복 요청으로 기존 회원 정보가 변경됐습니다.'; end if;
end;
$$;
rollback;
