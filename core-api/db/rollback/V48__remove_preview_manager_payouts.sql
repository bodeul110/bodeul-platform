-- 사용 이력이 있으면 모의 지급이라도 확인 기록을 지우지 않는다.
begin;
lock table bodeul.preview_payout_wallets, bodeul.preview_payouts in access exclusive mode;
do $$
begin
    if exists (select from bodeul.preview_payout_wallets) or exists (select from bodeul.preview_payouts) then
        raise exception '가상 계좌 또는 모의 출금 기록이 남아 있습니다.';
    end if;
end $$;
drop function bodeul.read_preview_payout_wallet(uuid), bodeul.save_preview_payout(uuid,bigint,text,bigint),
    bodeul.list_preview_payouts(uuid,integer), bodeul.confirm_preview_payout(uuid,uuid,text,bigint);
drop table bodeul.preview_payouts, bodeul.preview_payout_wallets;
commit;
