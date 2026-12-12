package com.bodeul.core.voice;

import java.util.List;
import java.util.UUID;

import com.bodeul.core.auth.AppUserRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 매니저 앱이 쓰는 창구. 녹음 내용은 여기를 지나지 않는다. 올릴 주소를 받고, 다 올렸다고 알리고, 초안을 받는다. */
@RestController
@RequestMapping("/api/companion-sessions/{sessionId}/voice-report-drafts")
@Profile("(preview | voice-report-draft-test) & !production")
@ConditionalOnProperty(name = "bodeul.voice-analysis.enabled", havingValue = "true")
class VoiceReportDraftController {

    private final VoiceReportDraftService draftService;

    VoiceReportDraftController(VoiceReportDraftService draftService) {
        this.draftService = draftService;
    }

    @PostMapping
    ResponseEntity<VoiceReportDraftService.CreatedDraft> create(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @RequestBody CreateRequest request) {
        return noStore(draftService.create(appUser, sessionId, request == null ? null : request.toCommand()));
    }

    @GetMapping
    ResponseEntity<DraftsResponse> list(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId) {
        return noStore(new DraftsResponse(draftService.list(appUser, sessionId)));
    }

    @GetMapping("/{draftId}")
    ResponseEntity<VoiceReportDraftService.DraftView> get(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @PathVariable UUID draftId) {
        return noStore(draftService.get(appUser, sessionId, draftId));
    }

    @PostMapping("/{draftId}/queue")
    ResponseEntity<VoiceReportDraftService.DraftView> queue(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @PathVariable UUID draftId) {
        return noStore(draftService.queue(appUser, sessionId, draftId));
    }

    @PostMapping("/{draftId}/confirm")
    ResponseEntity<VoiceReportDraftService.DraftView> confirm(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @PathVariable UUID draftId) {
        return noStore(draftService.confirm(appUser, sessionId, draftId));
    }

    @PostMapping("/{draftId}/discard")
    ResponseEntity<VoiceReportDraftService.DraftView> discard(
            @AuthenticationPrincipal AppUserRepository.AppUser appUser,
            @PathVariable UUID sessionId,
            @PathVariable UUID draftId) {
        return noStore(draftService.discard(appUser, sessionId, draftId));
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    record DraftsResponse(List<VoiceReportDraftService.DraftView> drafts) {
    }

    record CreateRequest(
            UUID clientRequestId,
            String contentType,
            Long sizeBytes,
            Integer speakers,
            String consultDate) {

        VoiceReportDraftService.CreateCommand toCommand() {
            return new VoiceReportDraftService.CreateCommand(
                    clientRequestId,
                    contentType,
                    sizeBytes,
                    speakers,
                    consultDate);
        }
    }
}
