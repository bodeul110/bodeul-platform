package com.bodeul.core.session;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/companion-sessions")
@Profile({"database", "companion-session-test"})
class CompanionSessionController {

    private final CompanionSessionService sessionService;

    CompanionSessionController(CompanionSessionService sessionService) {
        this.sessionService = sessionService;
    }

    @GetMapping
    ResponseEntity<SessionsResponse> getMySessions(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser) {
        return noStore(new SessionsResponse(sessionService.getMySessions(appUser)));
    }

    @GetMapping("/{sessionId}")
    ResponseEntity<CompanionSessionService.SessionView> getSession(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId) {
        return noStore(sessionService.getSession(appUser, sessionId));
    }

    @PatchMapping("/{sessionId}")
    ResponseEntity<CompanionSessionService.SessionView> updateSession(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody UpdateSessionRequest request) {
        return noStore(sessionService.updateSession(
                appUser,
                sessionId,
                request == null ? null : request.toCommand()));
    }

    // 이전 서버가 모르는 필드를 무시하고 보호자 안내만 저장하지 않도록 별도 주소를 사용한다.
    @PatchMapping("/{sessionId}/step-note")
    ResponseEntity<CompanionSessionService.SessionView> updateStepNote(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody StepNoteRequest request) {
        if (request == null || request.version() == null || request.version() < 0 || request.stepNote() == null) {
            throw CompanionSessionException.invalidRequest("단계와 기록 내용을 확인해 주세요.");
        }
        SessionStepNotes.Edit note = request.stepNote();
        if (request.confirmReception() && (!("RECEPTION_QUEUE".equals(note.stepCode())
                || "LEGACY_CORE_RECEPTION".equals(note.stepCode()))
                || note.text() == null || note.text().isBlank())) {
            throw CompanionSessionException.invalidRequest("접수 단계의 대기 정보만 함께 전달할 수 있습니다.");
        }
        return noStore(sessionService.updateSession(appUser, sessionId,
                new CompanionSessionService.UpdateSessionCommand(request.version(),
                        request.confirmReception() ? note.text() : null, null, null, null, null,
                        null, null, null, null, null, null, note)));
    }

    @PostMapping("/{sessionId}/advance")
    ResponseEntity<CompanionSessionService.SessionView> advanceSession(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody VersionRequest request) {
        long version = request == null || request.version() == null ? -1 : request.version();
        return noStore(sessionService.advanceSession(appUser, sessionId, version));
    }

    @PostMapping("/{sessionId}/care-end")
    ResponseEntity<CompanionSessionService.SessionView> endCare(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody VersionRequest request) {
        long version = request == null || request.version() == null ? -1 : request.version();
        return noStore(sessionService.endCare(appUser, sessionId, version));
    }

    record FinalCheckRequest(Long revision, PatientFinalCheck form) {}

    @GetMapping("/{sessionId}/final-check")
    ResponseEntity<PatientFinalCheck.View> getFinalCheck(@AuthenticationPrincipal AppUserRepository.AppUser user,
            @PathVariable UUID sessionId) {
        return noStore(sessionService.getFinalCheck(user, sessionId));
    }

    @PutMapping("/{sessionId}/final-check")
    ResponseEntity<PatientFinalCheck.View> saveFinalCheck(@AuthenticationPrincipal AppUserRepository.AppUser user,
            @PathVariable UUID sessionId, @RequestBody FinalCheckRequest request) {
        return finalCheck(user, sessionId, request, false);
    }

    @PostMapping("/{sessionId}/final-check/complete")
    ResponseEntity<PatientFinalCheck.View> completeFinalCheck(@AuthenticationPrincipal AppUserRepository.AppUser user,
            @PathVariable UUID sessionId, @RequestBody FinalCheckRequest request) {
        return finalCheck(user, sessionId, request, true);
    }

    private ResponseEntity<PatientFinalCheck.View> finalCheck(AppUserRepository.AppUser user, UUID id,
            FinalCheckRequest request, boolean complete) {
        if (request == null || request.revision() == null) {
            throw CompanionSessionException.invalidRequest("최종 확인 버전이 필요합니다.");
        }
        return noStore(sessionService.writeFinalCheck(user, id, request.revision(), request.form(), complete));
    }

    @GetMapping("/{sessionId}/report")
    ResponseEntity<CompanionSessionService.ReportView> getReport(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId) {
        return noStore(sessionService.getReport(appUser, sessionId));
    }

    @PutMapping("/{sessionId}/report")
    ResponseEntity<CompanionSessionService.ReportView> submitReport(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody SubmitReportRequest request) {
        return noStore(sessionService.submitReport(
                appUser,
                sessionId,
                request == null ? null : request.toCommand()));
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    record SessionsResponse(List<CompanionSessionService.SessionView> sessions) {
    }

    record VersionRequest(Long version) {
    }

    record StepNoteRequest(Long version, SessionStepNotes.Edit stepNote, boolean confirmReception) {
    }

    record UpdateSessionRequest(
            Long version,
            String guardianUpdate,
            String locationSummary,
            String fieldPhotoNote,
            String medicationNote,
            String pharmacySummary,
            Boolean preConsultationConfirmed,
            Boolean prescriptionCollected,
            Boolean pharmacyCompleted,
            Boolean medicationGuidanceCompleted,
            Boolean liveLocationSharingActive,
            String locationAlertStage,
            SessionStepNotes.Edit stepNote) {

        CompanionSessionService.UpdateSessionCommand toCommand() {
            if (stepNote != null) {
                throw CompanionSessionException.invalidRequest("단계 기록은 전용 저장 경로로 전송해 주세요.");
            }
            return new CompanionSessionService.UpdateSessionCommand(
                    version == null ? -1 : version,
                    guardianUpdate,
                    locationSummary,
                    fieldPhotoNote,
                    medicationNote,
                    pharmacySummary,
                    preConsultationConfirmed,
                    prescriptionCollected,
                    pharmacyCompleted,
                    medicationGuidanceCompleted,
                    liveLocationSharingActive,
                    locationAlertStage);
        }
    }

    record SubmitReportRequest(
            Long version,
            String summary,
            String treatmentNotes,
            String medicationNotes,
            String medicationName,
            String medicationChangeSummary,
            String medicationScheduleNote,
            String medicationComparisonDecisionCode,
            String medicationComparisonNote,
            String nextVisitAt,
            String managerJournal) {

        CompanionSessionService.SubmitReportCommand toCommand() {
            return new CompanionSessionService.SubmitReportCommand(
                    version == null ? -1 : version,
                    summary,
                    treatmentNotes,
                    medicationNotes,
                    medicationName,
                    medicationChangeSummary,
                    medicationScheduleNote,
                    medicationComparisonDecisionCode,
                    medicationComparisonNote,
                    nextVisitAt,
                    managerJournal);
        }
    }
}
