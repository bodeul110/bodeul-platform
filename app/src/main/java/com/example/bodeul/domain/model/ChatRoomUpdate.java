package com.example.bodeul.domain.model;

/** 본문과 읽음 위치를 내려받지 않는 채팅 목록 전용 값. 메시지가 없으면 마지막 시각은 0이다. */
public record ChatRoomUpdate(long lastMessageAtMillis, boolean unread) {}
