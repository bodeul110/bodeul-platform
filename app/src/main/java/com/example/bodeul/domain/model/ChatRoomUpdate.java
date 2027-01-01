package com.example.bodeul.domain.model;

/** 미확인 개수는 100부터 99+로 표시한다. 구버전 응답은 개수를 추정하지 않는다. */
public record ChatRoomUpdate(long lastMessageAtMillis, boolean unread, int unreadCount, String preview, String portrait) {
    public ChatRoomUpdate(long lastMessageAtMillis, boolean unread, int unreadCount, String preview) {
        this(lastMessageAtMillis, unread, unreadCount, preview, "");
    }
    public ChatRoomUpdate(long lastMessageAtMillis, boolean unread) {
        this(lastMessageAtMillis, unread, 0, "");
    }

    @Override public String toString() { return "ChatRoomUpdate[채팅 요약]"; }
}
