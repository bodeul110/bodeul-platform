package com.bodeul.core.voice;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;

/** 매니저가 진료 녹음으로 리포트 초안을 만들고 받아 보는 흐름. 확정 리포트 저장은 기존 리포트 API 가 맡는다. */
public interface VoiceReportDraftService {

    /** 초안을 만들고 녹음을 올릴 주소를 준다. 같은 요청 번호로 다시 부르면 같은 초안이 온다. */
    CreatedDraft create(AppUserRepository.AppUser appUser, UUID sessionId, CreateCommand command);

    /** 녹음을 다 올렸다고 알린다. 분석 대기로 넘어간다. */
    DraftView queue(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId);

    DraftView get(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId);

    /** 이 동행의 최근 초안들. 초안 내용과 대화록은 싣지 않는다. */
    List<DraftView> list(AppUserRepository.AppUser appUser, UUID sessionId);

    /** 매니저가 초안을 확인해 리포트에 반영했다. 초안 원문은 바로 파기한다. */
    DraftView confirm(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId);

    /** 초안을 쓰지 않기로 했다. 녹음과 초안 원문을 바로 파기한다. */
    DraftView discard(AppUserRepository.AppUser appUser, UUID sessionId, UUID draftId);

    record CreateCommand(
            UUID clientRequestId,
            String contentType,
            Long sizeBytes,
            Integer speakers,
            String consultDate) {
    }

    record CreatedDraft(DraftView draft, UploadView upload) {
    }

    /**
     * @param url 녹음을 올릴 주소. 이 주소로 PUT 한다
     * @param headers 올릴 때 그대로 붙여야 하는 헤더
     */
    record UploadView(String url, String method, Map<String, String> headers, String expiresAt) {
    }

    /**
     * @param status UPLOADING, QUEUED, PROCESSING, READY, FAILED, CONFIRMED, DISCARDED, EXPIRED
     * @param reportDraft 준비됐을 때만. 리포트 저장 요청과 칸 이름이 같다
     * @param reportSummary 준비됐을 때만. 초안을 "앞말 - 뒷말" 낱말로 줄인 요약본. 화면이 그림으로 그린다
     * @param speakerReviewNeeded 누가 말했는지 가려내기 어려웠던 녹음이다. 매니저가 더 꼼꼼히 봐야 한다
     * @param transcript 준비됐을 때만. 매니저가 초안의 근거를 확인하는 대화록
     */
    record DraftView(
            UUID id,
            UUID companionSessionId,
            String status,
            String errorCode,
            String createdAt,
            String expiresAt,
            ReportDraftView reportDraft,
            List<SummaryItemView> reportSummary,
            Boolean speakerReviewNeeded,
            List<TranscriptLineView> transcript) {
    }

    record ReportDraftView(
            String summary,
            String treatmentNotes,
            String medicationNotes,
            String medicationName,
            String medicationChangeSummary,
            String medicationScheduleNote,
            String nextVisitAt,
            String nextVisitNote) {
    }

    /**
     * 요약본 항목 하나. 예: kind=duration, label=약, value=5일.
     *
     * @param kind diagnosis, normal, test, medication, change, how, duration, caution, lifestyle, homework, next_visit
     * @param label 앞말. 약에 딸린 항목이면 약 이름
     * @param value 뒷말. 낱말 여럿은 " · " 로 나뉜다
     * @param atMs 근거 문장이 녹음에서 나온 자리
     * @param quote 근거 문장. 매니저가 항목을 눌러 원문을 확인한다
     * @param date 다음 진료 날짜를 말했을 때만. reportDraft.nextVisitAt 과 같은 꼴
     */
    record SummaryItemView(String kind, String label, String value, long atMs, String quote, String date) {
    }

    record TranscriptLineView(long startMs, String role, String text) {
    }
}
