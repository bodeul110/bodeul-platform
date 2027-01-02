package com.example.bodeul.ui.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CompanionChatMessageItemModel {
    private final String senderLabel;
    private final String dateLabel;
    private final long sentAtMillis;
    private final String body;
    private final String sentAtLabel;
    private final boolean mine;
    private final boolean fromManager;
    private final List<CompanionChatAttachmentItemModel> attachments;

    public CompanionChatMessageItemModel(
            long sentAtMillis,
            String dateLabel,
            String senderLabel,
            String body,
            String sentAtLabel,
            boolean mine,
            boolean fromManager,
            List<CompanionChatAttachmentItemModel> attachments
    ) {
        this.sentAtMillis = sentAtMillis;
        this.dateLabel = dateLabel;
        this.senderLabel = senderLabel;
        this.body = body;
        this.sentAtLabel = sentAtLabel;
        this.mine = mine;
        this.fromManager = fromManager;
        this.attachments = attachments == null
                ? new ArrayList<>()
                : new ArrayList<>(attachments);
    }

    public String getSenderLabel() {
        return senderLabel;
    }

    long sentAtMillis() { return sentAtMillis; }

    public String getDateLabel() { return dateLabel; }

    public String getBody() {
        return body;
    }

    public String getSentAtLabel() {
        return sentAtLabel;
    }

    public boolean isMine() {
        return mine;
    }

    public boolean isIncomingManager() { return !mine && fromManager; }

    public boolean hasBody() {
        return body != null && !body.trim().isEmpty();
    }

    public boolean hasAttachment() {
        return !attachments.isEmpty();
    }

    public List<CompanionChatAttachmentItemModel> getAttachments() {
        return Collections.unmodifiableList(attachments);
    }
}
