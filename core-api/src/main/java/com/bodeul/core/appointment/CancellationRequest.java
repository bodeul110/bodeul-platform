package com.bodeul.core.appointment;

import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

record CancellationRequest(long version, String reasonCode, String memo) {
    private static final Set<String> REASONS = Set.of("PERSONAL", "HEALTH", "TRANSPORT", "OTHER");

    static CancellationRequest parse(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 3
                || !body.path("version").isIntegralNumber() || !body.path("version").canConvertToLong()
                || !body.path("reasonCode").isTextual() || !body.path("memo").isTextual()) {
            throw AppointmentException.invalidRequest("예약 버전과 취소 사유를 확인해 주세요.");
        }
        return new CancellationRequest(body.get("version").longValue(), body.get("reasonCode").textValue(),
                body.get("memo").textValue());
    }

    CancellationRequest {
        if (version < 0 || reasonCode == null || !REASONS.contains(reasonCode) || memo == null) {
            throw AppointmentException.invalidRequest("예약 버전과 취소 사유를 확인해 주세요.");
        }
        memo = memo.trim();
        if (memo.codePointCount(0, memo.length()) > 100 || memo.indexOf('\0') >= 0
                || ("OTHER".equals(reasonCode) ? memo.isBlank() : !memo.isEmpty())) {
            throw AppointmentException.invalidRequest("기타 사유를 선택한 경우에만 100자 이내로 입력해 주세요.");
        }
    }

    @Override
    public String toString() {
        return "CancellationRequest[비공개]";
    }
}
