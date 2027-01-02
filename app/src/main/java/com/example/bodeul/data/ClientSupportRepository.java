package com.example.bodeul.data;

import com.example.bodeul.domain.model.ClientSupportCategory;
import com.example.bodeul.domain.model.SupportPhoto;
import com.example.bodeul.domain.model.ClientSupportRequest;
import com.example.bodeul.domain.model.User;

import java.util.List;

/**
 * 환자와 보호자의 문의 접수와 내역 조회를 담당하는 저장소 계약이다.
 */
public interface ClientSupportRepository {
    void getClientSupportRequests(
            User currentUser,
            RepositoryCallback<List<ClientSupportRequest>> callback
    );

    void submitClientSupportRequest(
            User currentUser,
            String appointmentRequestId,
            ClientSupportCategory category,
            String title,
            String body,
            RepositoryCallback<List<ClientSupportRequest>> callback
    );

    /** 목록을 불러온 뒤 새 답변이 도착하면 그 답변은 읽지 않은 상태로 둔다. */
    record Response(String id, long answeredAt, String text) {
        public boolean matches(User owner, ClientSupportRequest current) {
            return current != null && owner != null && owner.getId().equals(current.getUserId())
                    && owner.getRole() == current.getUserRole() && id.equals(current.getId())
                    && answeredAt > 0 && answeredAt == current.getRespondedAtMillis()
                    && current.hasUnreadResponse() && text.equals(current.getResponseText());
        }

        @Override public String toString() { return "문의 답변 확인"; }
    }

    void markClientSupportResponsesRead(
            User currentUser, List<Response> visible,
            RepositoryCallback<Void> callback
    );

    boolean isFirebaseBacked();

    default boolean supportsClientPhoto() { return false; }

    default void submitClientSupportRequest(User user, String appointmentId, ClientSupportCategory category,
            String title, String body, SupportPhoto photo, RepositoryCallback<List<ClientSupportRequest>> callback) {
        callback.onError("현재 문의 사진을 첨부할 수 없습니다.");
    }
}
