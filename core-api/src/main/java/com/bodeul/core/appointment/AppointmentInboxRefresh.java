package com.bodeul.core.appointment;

import java.util.List;
import java.util.UUID;

/** 예약 식별자는 서버에서 수신자를 다시 찾을 때만 사용한다. */
public record AppointmentInboxRefresh(UUID appointmentId, boolean patientOnly) {
    public interface Sender {
        void refreshInbox(List<UUID> users);
    }
}
