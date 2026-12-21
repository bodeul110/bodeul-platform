-- 신청을 끈 뒤 사용한다. 직접 매칭 이력을 삭제하거나 관리자 배정으로 바꾸지 않는다.
begin;
lock table bodeul.companion_session_assignment_audits in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.companion_session_assignment_audits where assignment_source = 'MANAGER') then
        raise exception '매니저 직접 매칭 이력이 남아 있어 V32를 되돌릴 수 없습니다.';
    end if;
end;
$$;
drop function bodeul.claim_manager_match(uuid, uuid, bigint);
drop function bodeul.manager_match_offers(uuid);
drop trigger companion_assignment_admin_role_guard on bodeul.companion_session_assignment_audits;
create trigger companion_assignment_admin_role_guard
before insert on bodeul.companion_session_assignment_audits
for each row execute function bodeul.enforce_assignment_actor_admin_role();
alter table bodeul.companion_session_assignment_audits
    drop constraint ck_assignment_actor,
    alter column actor_admin_user_id set not null,
    drop column assignment_source;
comment on table bodeul.companion_session_assignment_audits is '관리자 서버의 매니저 배정 변경 이력';
commit;
