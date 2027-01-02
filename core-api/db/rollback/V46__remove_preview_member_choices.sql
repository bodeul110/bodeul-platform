begin;
lock table bodeul.preview_member_choices in access exclusive mode;
do $$ begin
    if exists(select from bodeul.preview_member_choices) then
        raise exception '사용자 선택 또는 탈퇴 신청 기록이 남아 있습니다.';
    end if;
end $$;
drop function bodeul.preview_member_inventory(uuid);
drop function bodeul.inspect_pending_qualification(uuid,text,text,bigint);
drop function bodeul.list_preview_member_requests(uuid,text,int);
drop function bodeul.save_preview_member_choice(uuid,bigint,text,boolean);
drop function bodeul.enroll_preview_member_with_choices(text,text,text,text,text,boolean,boolean);
drop table bodeul.preview_member_choices;
commit;
