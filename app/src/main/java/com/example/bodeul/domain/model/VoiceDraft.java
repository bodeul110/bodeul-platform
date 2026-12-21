package com.example.bodeul.domain.model;

import java.util.List;
import java.util.UUID;

/** 확인 전에는 환자·보호자 리포트나 기기 저장 상태에 포함하지 않는 분석 결과. */
public final class VoiceDraft {
    public enum Status { UPLOADING, QUEUED, PROCESSING, READY, FAILED, CONFIRMED, DISCARDED, EXPIRED }

    public record Evidence(String summary, String quote) {}

    public final UUID id;
    public final Status status;
    public final boolean speakerReviewNeeded;
    public final String treatment;
    public final String medication;
    public final String medicationName;
    public final String changes;
    public final String schedule;
    public final String nextVisit;
    public final List<Evidence> evidence;
    public final List<String> transcript;

    public VoiceDraft(UUID id, Status status, boolean speakerReviewNeeded,
                      String treatment, String medication, String medicationName, String changes,
                      String schedule, String nextVisit, List<Evidence> evidence, List<String> transcript) {
        this.id = id;
        this.status = status;
        this.speakerReviewNeeded = speakerReviewNeeded;
        this.treatment = treatment;
        this.medication = medication;
        this.medicationName = medicationName;
        this.changes = changes;
        this.schedule = schedule;
        this.nextVisit = nextVisit;
        this.evidence = evidence;
        this.transcript = transcript;
    }

    public boolean analyzing() {
        return status == Status.QUEUED || status == Status.PROCESSING;
    }

    public boolean closed() {
        return status == Status.DISCARDED || status == Status.CONFIRMED || status == Status.EXPIRED;
    }
}
