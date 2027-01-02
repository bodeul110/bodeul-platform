-- 닫은 대화를 다시 노출하지 않는다. 데이터가 있으면 이전 앱으로의 전환도 중단한다.
do $$
begin
    lock table bodeul.companion_chat_read_receipts in access exclusive mode;
    if exists (select 1 from bodeul.companion_chat_read_receipts where left_at is not null) then
        raise exception '채팅 나가기 기록이 있어 롤백을 중단합니다.';
    end if;
    alter table bodeul.companion_chat_read_receipts drop column left_at;
end $$;
