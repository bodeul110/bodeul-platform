begin;
lock table bodeul.appointment_follow_ups in access exclusive mode;
do $$
begin
    if exists (select from bodeul.appointment_follow_ups
               where num_nonnulls(review_kindness, review_professionalism, review_communication) > 0) then
        raise exception '환자가 저장한 별점이 있어 롤백하지 않습니다.';
    end if;
end $$;
alter table bodeul.appointment_follow_ups
    drop constraint ck_follow_up_review_stars,
    drop column review_kindness,
    drop column review_professionalism,
    drop column review_communication;
commit;
