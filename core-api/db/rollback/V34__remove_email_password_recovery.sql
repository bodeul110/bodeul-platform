-- 발송 중지 후 기존 인증번호와 발급 한도가 모두 만료된 뒤에만 되돌린다.
do $$
begin
    if exists (select from bodeul.email_recovery_requests
               where created_at > clock_timestamp() - interval '24 hours') then
        raise exception '최근 발급 요청이 있어 인증번호 기능을 제거할 수 없습니다.';
    end if;
end;
$$;
drop function bodeul.consume_email_recovery(uuid, bytea, bytea);
drop function bodeul.activate_email_recovery(uuid, bytea, bytea);
drop function bodeul.reserve_email_recovery(uuid, bytea);
drop table bodeul.email_recovery_requests;
