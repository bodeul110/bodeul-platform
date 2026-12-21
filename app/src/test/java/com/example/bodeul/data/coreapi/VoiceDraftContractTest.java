package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.VoiceDraft;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.UUID;

import static org.junit.Assert.*;

public class VoiceDraftContractTest {
    private final UUID session = UUID.randomUUID();
    private final UUID id = UUID.randomUUID();

    @Test public void onlySignedCreateOnlyUploadsToThisDevObjectAreAccepted() throws Exception {
        JSONObject headers = new JSONObject().put("Content-Type", "audio/mp4")
                .put("x-goog-if-generation-match", "0")
                .put("x-goog-content-length-range", "1,1024");
        String url = "https://storage.googleapis.com/bodeul-dev-voice-test/voice-report-drafts/"
                + session + "/" + id + ".m4a?X-Goog-Signature=test";
        JSONObject upload = new JSONObject().put("url", url).put("method", "PUT").put("headers", headers);
        assertEquals(url, VoiceRecordingUpload.checkedTarget(upload, session, id, 1024).toString());
        for (String invalid : new String[]{url.replace("https:", "http:"),
                url.replace("storage.googleapis.com", "other.invalid"),
                url.replace("dev", "prod"), url.replace(session.toString(), UUID.randomUUID().toString()),
                url.replace(id.toString(), UUID.randomUUID().toString())}) {
            upload.put("url", invalid);
            assertThrows(IOException.class, () -> VoiceRecordingUpload.checkedTarget(upload, session, id, 1024));
        }
        upload.put("url", url);
        assertThrows(IOException.class, () -> VoiceRecordingUpload.checkedTarget(upload, session, id, 2048));
        headers.put("Authorization", "unexpected");
        assertThrows(IOException.class, () -> VoiceRecordingUpload.checkedTarget(upload, session, id, 1024));
    }

    @Test public void reviewPreservesEvidenceButNeverExposesOtherSessionsOrExpiredText() throws Exception {
        JSONObject row = new JSONObject().put("id", id.toString())
                .put("companionSessionId", session.toString()).put("status", "READY")
                .put("reportDraft", new JSONObject().put("treatmentNotes", "안내")
                        .put("nextVisitAt", JSONObject.NULL).put("nextVisitNote", "다음 주"))
                .put("reportSummary", new JSONArray().put(new JSONObject().put("label", "검사")
                        .put("atMs", 65500).put("value", "예정").put("quote", "검사 예정입니다.")))
                .put("transcript", new JSONArray().put(new JSONObject().put("role", "doctor")
                        .put("text", "검사 예정입니다.")));
        VoiceDraft ready = VoiceDraftJson.parse(row, session);
        assertTrue(ready.speakerReviewNeeded);
        assertEquals("다음 주", ready.nextVisit);
        assertEquals("안내", ready.treatment);
        assertEquals("검사  예정", ready.evidence.get(0).summary());
        assertEquals("[01:05] 검사 예정입니다.", ready.evidence.get(0).quote());
        assertTrue(ready.transcript.get(0).contains("의사"));
        assertThrows(JSONException.class, () -> VoiceDraftJson.parse(row, UUID.randomUUID()));
        for (String status : new String[]{"EXPIRED", "CONFIRMED", "DISCARDED", "FAILED", "PROCESSING"}) {
            VoiceDraft unavailable = VoiceDraftJson.parse(row.put("status", status), session);
            assertTrue(unavailable.evidence.isEmpty());
            assertTrue(unavailable.transcript.isEmpty());
            assertTrue(unavailable.treatment.isEmpty());
        }
    }
}
