package com.bodeul.core.voice;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface VoiceReportDraftRepository {

    /** 초안을 붙일 동행 세션. 누가 맡았는지와 지금 상태만 본다. */
    Optional<SessionAccess> findSession(UUID sessionId);

    Optional<Draft> findByClientRequest(UUID sessionId, UUID clientRequestId);

    /** 지난 하루 동안 이 세션에 만든 초안 수. 한 세션에 녹음을 끝없이 올리지 못하게 막는 데 쓴다. */
    int countCreatedWithinLastDay(UUID sessionId);

    /** 새 초안을 올리는 중 상태로 만든다. 같은 요청 번호로 이미 있으면 그것을 돌려준다. */
    Draft createOrGet(NewDraft draft);

    Optional<Draft> find(UUID sessionId, UUID draftId);

    /** 최근 초안들. 결과 원문은 싣지 않는다. */
    List<Draft> findRecent(UUID sessionId, int limit);

    /** 올리기를 마친 초안을 분석 대기로 넘긴다. 올리는 중이 아니거나 기한이 지났으면 false. */
    boolean markQueued(UUID sessionId, UUID draftId, long audioSizeBytes);

    /**
     * 초안을 닫는다(확인 또는 버림). 결과 원문은 그 자리에서 파기한다.
     *
     * @return 닫았으면 녹음 위치(없으면 빈 글), 그 상태에서는 닫을 수 없으면 비어 있음
     */
    Optional<String> close(UUID sessionId, UUID draftId, String outcome, Collection<String> fromStatuses);

    record SessionAccess(UUID managerUserId, String currentStatus, String departmentName, String stepCode,
                         String reportStatus) {
    }

    record NewDraft(
            UUID id,
            UUID sessionId,
            UUID requestedByUserId,
            UUID clientRequestId,
            String audioStoragePath,
            String audioContentType,
            long audioSizeBytes,
            String department,
            Integer speakers,
            LocalDate consultDate,
            Duration retention) {
    }

    /**
     * @param expired 보관 기한이 지났는지. 지났으면 결과 원문은 싣지 않는다
     * @param resultJson 분석 결과 원문. 하나를 콕 집어 읽을 때만, 준비 상태이고 기한 안일 때만 있다
     */
    record Draft(
            UUID id,
            UUID sessionId,
            String status,
            String audioStoragePath,
            String audioContentType,
            Long audioSizeBytes,
            String errorCode,
            Instant createdAt,
            Instant expiresAt,
            boolean expired,
            String resultJson) {
    }
}
