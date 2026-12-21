alter table bodeul.appointment_follow_ups
    add column review_kindness smallint,
    add column review_professionalism smallint,
    add column review_communication smallint,
    add constraint ck_follow_up_review_stars check (
        num_nonnulls(review_kindness, review_professionalism, review_communication) = 0
        or (num_nonnulls(review_kindness, review_professionalism, review_communication) = 3
            and review_kindness between 1 and 5
            and review_professionalism between 1 and 5
            and review_communication between 1 and 5)
    );

comment on column bodeul.appointment_follow_ups.review_kindness is '친절도 1~5점. 미평가·과거 종합 평가는 빈값';
comment on column bodeul.appointment_follow_ups.review_professionalism is '전문성 1~5점';
comment on column bodeul.appointment_follow_ups.review_communication is '소통 만족도 1~5점';

grant insert (review_kindness, review_professionalism, review_communication),
      update (review_kindness, review_professionalism, review_communication)
    on table bodeul.appointment_follow_ups to bodeul_core_runtime;
