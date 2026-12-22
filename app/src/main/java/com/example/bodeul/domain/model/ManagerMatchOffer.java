package com.example.bodeul.domain.model;

import java.util.UUID;

/** 배정 전 목록과 상세에서 함께 쓰는 공개 일정. 환자나 요청자 정보는 담지 않는다. */
public final class ManagerMatchOffer {
    public enum Result { CONFIRMED, DEPOSIT_PENDING, TAKEN, CHANGED, UNAVAILABLE, FORBIDDEN }

    private final UUID id;
    private final long version;
    private final String hospital;
    private final String meetingAt;
    private final String hospitalAt;

    public ManagerMatchOffer(UUID id, long version, String hospital, String meetingAt, String hospitalAt) {
        this.id = id;
        this.version = version;
        this.hospital = hospital;
        this.meetingAt = meetingAt;
        this.hospitalAt = hospitalAt == null ? "" : hospitalAt;
    }

    public UUID getId() { return id; }
    public long getVersion() { return version; }
    public String getHospital() { return hospital; }
    public String getMeetingAt() { return meetingAt; }
    public String getHospitalAt() { return hospitalAt; }
}
