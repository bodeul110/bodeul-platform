package com.example.bodeul.data;

import com.example.bodeul.domain.model.VoiceDraft;

import java.util.UUID;

public interface VoiceDraftRepository {
    boolean active();
    void latest(RepositoryCallback<VoiceDraft> callback);
    void upload(VoiceRecordingStore.Pending recording, RepositoryCallback<VoiceDraft> callback);
    void review(UUID id, RepositoryCallback<VoiceDraft> callback);
    void discard(UUID id, RepositoryCallback<VoiceDraft> callback);
    void confirm(UUID id, RepositoryCallback<VoiceDraft> callback);
}
