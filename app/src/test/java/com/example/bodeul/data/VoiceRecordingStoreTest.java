package com.example.bodeul.data;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.UUID;

import static org.junit.Assert.*;

public class VoiceRecordingStoreTest {
    @Rule public TemporaryFolder root = new TemporaryFolder();

    @Test public void completedFileCanRetryWithSameRequestButNotFromAnotherSessionOrAccount() throws Exception {
        UUID session = UUID.randomUUID();
        VoiceRecordingStore store = new VoiceRecordingStore(root.getRoot(), "first", session);
        File partial = store.begin();
        Files.write(partial.toPath(), new byte[] {1, 2, 3});
        assertNull(store.pending());
        VoiceRecordingStore.Pending pending = store.finish(partial);
        assertFalse(pending.audio.getName().contains("first"));
        assertFalse(pending.audio.getName().contains(session.toString()));
        assertThrows(IOException.class, store::begin);
        assertNull(new VoiceRecordingStore(root.getRoot(), "second", session).pending());
        assertNull(new VoiceRecordingStore(root.getRoot(), "first", UUID.randomUUID()).pending());
        assertEquals(pending.requestId,
                new VoiceRecordingStore(root.getRoot(), "first", session).pending().requestId);
        assertTrue(pending.audio.setLastModified(System.currentTimeMillis() - 86_401_000L));
        assertNull(store.pending());
        assertFalse(pending.audio.exists());
    }

    @Test public void crashLeftoversAndEmptyAudioAreNeverSent() throws Exception {
        VoiceRecordingStore store = new VoiceRecordingStore(root.getRoot(), "first", UUID.randomUUID());
        File partial = store.begin();
        assertThrows(IOException.class, () -> store.finish(partial));
        VoiceRecordingStore.cleanup(root.getRoot());
        assertFalse(partial.exists());
        assertNull(store.pending());
    }
}
