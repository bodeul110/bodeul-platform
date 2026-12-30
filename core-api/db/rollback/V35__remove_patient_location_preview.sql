-- 자동으로 동의 이력을 지우거나 기존 동의 설정을 바꾸지 않는다.
begin;
set local role bodeul_migration;
lock table bodeul.patient_location_shares in access exclusive mode;
do $$
begin
    if exists (select 1 from bodeul.patient_location_shares)
       or exists (select 1 from bodeul.guardian_sharing_consent_settings where location_sharing_enabled)
       or exists (select 1 from bodeul.guardian_sharing_consents where scopes ? 'LOCATION' and revoked_at is null) then
        raise exception '위치 기능이 켜져 있거나 동의 이력이 있어 롤백하지 않습니다.';
    end if;
end;
$$;
drop trigger close_patient_location_consent on bodeul.guardian_sharing_consents;
drop trigger close_patient_location_policy on bodeul.guardian_sharing_consent_settings;
drop trigger close_patient_location_session on bodeul.companion_sessions;
drop trigger close_patient_location_appointment on bodeul.appointment_requests;
drop function bodeul.patient_location_preview(text,uuid,uuid,uuid,double precision,double precision,timestamptz);
drop function bodeul.expire_patient_location_shares();
drop function bodeul.close_patient_location_shares();
drop table bodeul.patient_location_shares;
commit;
