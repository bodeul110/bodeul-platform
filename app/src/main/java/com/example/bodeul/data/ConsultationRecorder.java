package com.example.bodeul.data;

import android.media.MediaRecorder;

import java.io.File;
import java.io.IOException;

/** 화면을 벗어나면 종료한다. 정상적으로 닫힌 MPEG-4 파일만 업로드 대상으로 넘긴다. */
public final class ConsultationRecorder {
    private final VoiceRecordingStore store;
    private MediaRecorder recorder;
    private File partial;

    public ConsultationRecorder(VoiceRecordingStore store) {
        this.store = store;
    }

    public boolean active() {
        return recorder != null;
    }

    @SuppressWarnings("deprecation")
    public void start(Runnable error) throws IOException {
        if (active()) throw new IllegalStateException();
        partial = store.begin();
        try {
            MediaRecorder next = new MediaRecorder();
            recorder = next;
            next.setAudioSource(MediaRecorder.AudioSource.MIC);
            next.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            next.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            next.setAudioChannels(1);
            next.setAudioSamplingRate(44100);
            next.setAudioEncodingBitRate(96000);
            next.setOutputFile(partial.getAbsolutePath());
            next.setOnErrorListener((source, what, extra) -> {
                if (source == recorder) error.run();
            });
            next.prepare();
            next.start();
        } catch (IOException | RuntimeException failure) {
            cancel();
            throw failure;
        }
    }

    public VoiceRecordingStore.Pending stop() throws IOException {
        if (!active()) throw new IOException();
        try {
            recorder.stop();
            return store.finish(partial);
        } finally {
            cancel();
        }
    }

    public void cancel() {
        if (recorder != null) {
            recorder.release();
            recorder = null;
        }
        if (partial != null) {
            partial.delete();
            partial = null;
        }
    }
}
