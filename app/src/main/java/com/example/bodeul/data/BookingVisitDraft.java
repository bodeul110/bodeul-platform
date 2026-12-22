package com.example.bodeul.data;

import androidx.annotation.Nullable;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingMeetingLocationSelection;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

/** 홈으로 돌아온 환자의 방문 선택 한 건만 메모리에 둔다. 입력 폼이나 결제 정보는 받지 않는다. */
public final class BookingVisitDraft {
    private static BookingVisitDraft current;
    private final String owner;
    public final BookingHospitalSelection hospital;
    public final BookingMeetingLocationSelection meeting;
    public final String meetingAt;
    public final String hospitalAt;

    public BookingVisitDraft(String owner, BookingHospitalSelection hospital,
            BookingMeetingLocationSelection meeting, String meetingAt, String hospitalAt) {
        this.owner = owner;
        this.hospital = hospital;
        this.meeting = meeting;
        this.meetingAt = meetingAt;
        this.hospitalAt = hospitalAt;
    }

    private boolean belongsTo(User account) {
        return account != null && account.getRole() == UserRole.PATIENT && owner != null
                && !owner.trim().isEmpty() && owner.equals(account.getId());
    }

    public static synchronized void save(User account, BookingVisitDraft visit) {
        if (visit != null && visit.belongsTo(account)) current = visit;
    }

    public static synchronized void checkAccount(User account) {
        if (current != null && !current.belongsTo(account)) current = null;
    }

    @Nullable public static synchronized BookingVisitDraft forUser(User account) {
        checkAccount(account);
        return current;
    }

    public static synchronized void clear() { current = null; }
}
