package com.example.bodeul.ui.chat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 완료 시각이 없는 단계는 처음 확인한 대화의 끝에 둔다. 이후 도착한 메시지가 카드 위에 묻히지 않는다. */
final class ChatMilestoneOrder {
    private String sessionId = "";
    private final Map<Integer, Long> seenThrough = new HashMap<>();

    void clear() {
        sessionId = "";
        seenThrough.clear();
    }

    int[] positions(ChatMilestones progress, List<CompanionChatMessageItemModel> messages) {
        if (!sessionId.equals(progress.sessionId())) {
            clear();
            sessionId = progress.sessionId();
        }
        long lastMessage = messages.isEmpty() ? Long.MIN_VALUE
                : messages.get(messages.size() - 1).sentAtMillis();
        int[] slots = new int[progress.steps().size()];
        Map<Integer, Long> current = new HashMap<>();
        int message = 0;
        for (int i = 0; i < slots.length; i++) {
            int group = progress.steps().get(i).group();
            long through = seenThrough.getOrDefault(group, lastMessage);
            if (progress.endedAt() > 0 && group != ChatMilestones.FINAL) {
                through = Math.min(through, progress.endedAt());
            }
            current.put(group, through);
            while (message < messages.size() && messages.get(message).sentAtMillis() <= through) message++;
            slots[i] = message;
        }
        seenThrough.clear();
        seenThrough.putAll(current);
        return slots;
    }
}
