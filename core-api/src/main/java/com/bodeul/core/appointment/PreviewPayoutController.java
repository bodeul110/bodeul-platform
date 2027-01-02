package com.bodeul.core.appointment;

import java.util.Set;
import com.bodeul.core.appointment.PreviewPayoutRepository.Wallet;
import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/appointments/manager-matches/preview-payouts")
@Profile(PreviewPaymentService.PROFILES)
@ConditionalOnProperty(name = {PreviewPaymentService.PROPERTY, PreviewCareDetailsService.PROPERTY,
        "bodeul.manager-matching.enabled"}, havingValue = "true")
class PreviewPayoutController {
    private static final Set<String> BANKS = Set.of("BLUE", "GREEN", "ORANGE", "PURPLE");
    private final ManagerMatchService managers;
    private final PreviewPayoutRepository repository;

    PreviewPayoutController(ManagerMatchService managers, PreviewPayoutRepository repository) {
        this.managers = managers;
        this.repository = repository;
    }

    @GetMapping
    ResponseEntity<Wallet> own(@AuthenticationPrincipal AppUser user, @RequestParam MultiValueMap<String, String> params) {
        if (!params.isEmpty()) throw invalid();
        managers.requireApprovedManager(user);
        return response(repository.read(user.id()));
    }

    @PostMapping
    ResponseEntity<Wallet> save(@AuthenticationPrincipal AppUser user, @RequestParam MultiValueMap<String, String> params,
                                @RequestBody JsonNode body) {
        if (!params.isEmpty() || body == null || !body.isObject() || body.size() != (body.has("amount") ? 3 : 2)
                || !body.path("bank").isTextual() || !BANKS.contains(body.get("bank").textValue())) throw invalid();
        long revision = number(body.path("revision"));
        long amount = body.has("amount") ? number(body.get("amount")) : 0;
        if (revision < 0 || revision == Long.MAX_VALUE
                || (body.has("amount") && (revision == 0 || amount < 1000 || amount % 1000 != 0))) throw invalid();
        managers.requireApprovedManager(user);
        return response(repository.save(user.id(), revision, body.get("bank").textValue(), amount));
    }

    private static long number(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToLong()) throw invalid();
        return value.longValue();
    }

    private static AppointmentException invalid() {
        return AppointmentException.invalidRequest("가상 계좌, 현재 버전과 1,000원 단위의 신청 금액을 확인해 주세요.");
    }

    private static ResponseEntity<Wallet> response(Wallet wallet) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(wallet);
    }
}
