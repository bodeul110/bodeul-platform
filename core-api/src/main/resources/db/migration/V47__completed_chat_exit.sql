-- 메시지·첨부·리포트를 삭제하지 않고 읽음 위치와 같은 참여자 단위로 나가기만 보존한다.
alter table bodeul.companion_chat_read_receipts add column left_at timestamptz;
comment on column bodeul.companion_chat_read_receipts.left_at is '완료된 동행 채팅을 본인 목록에서 영구히 닫은 시각';
grant insert (left_at), update (left_at) on bodeul.companion_chat_read_receipts to bodeul_core_runtime;
