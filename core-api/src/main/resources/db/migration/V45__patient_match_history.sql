-- 담당자가 반납하면 세션의 예약 FK가 비워진다. 환자 본인 알림에 필요한 시각만 복원한다.
create function bodeul.patient_match_history(p_patient uuid)
returns table (appointment_id uuid, appointment_at timestamptz, matched_at timestamptz, released_at timestamptz)
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
    select a.id, a.appointment_at, s.created_at, c.canceled_at
      from bodeul.app_users u
      join bodeul.appointment_requests a on a.patient_user_id = u.id
      join bodeul.appointment_cancellations c on c.appointment_id = a.id and c.actor_role = 'MANAGER'
      join bodeul.companion_sessions s on s.id = c.session_id and s.manager_user_id = c.actor_id
     where u.id = p_patient and u.role = 'PATIENT'
       and s.appointment_request_id is null and s.current_status = 'CANCELED'
     order by c.canceled_at desc, a.id, c.prior_version desc limit 100
$$;
alter function bodeul.patient_match_history(uuid) owner to bodeul_migration;
revoke all on function bodeul.patient_match_history(uuid) from public, anon, authenticated, service_role,
    bodeul_admin_runtime, bodeul_retention_runtime;
grant execute on function bodeul.patient_match_history(uuid) to bodeul_core_runtime;
