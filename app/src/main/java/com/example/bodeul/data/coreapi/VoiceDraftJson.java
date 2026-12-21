package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.VoiceDraft;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class VoiceDraftJson {
    private VoiceDraftJson() {}

    static VoiceDraft parse(JSONObject row, UUID session) throws JSONException {
        if (!session.toString().equals(row.getString("companionSessionId"))) {
            throw new JSONException("다른 동행의 음성 초안입니다.");
        }
        UUID id = UUID.fromString(row.getString("id"));
        VoiceDraft.Status status = VoiceDraft.Status.valueOf(row.getString("status"));
        boolean ready = status == VoiceDraft.Status.READY;
        JSONObject draft = ready ? row.optJSONObject("reportDraft") : null;
        String next = text(draft, "nextVisitNote");
        return new VoiceDraft(id, status, row.optBoolean("speakerReviewNeeded", true),
                text(draft, "treatmentNotes"), text(draft, "medicationNotes"),
                text(draft, "medicationName"), text(draft, "medicationChangeSummary"),
                text(draft, "medicationScheduleNote"), next.isEmpty() ? text(draft, "nextVisitAt") : next,
                evidence(ready ? row.optJSONArray("reportSummary") : null),
                transcript(ready ? row.optJSONArray("transcript") : null));
    }

    private static String text(JSONObject row, String key) {
        return row != null && row.opt(key) instanceof String ? row.optString(key).trim() : "";
    }

    private static String time(long millis) {
        long seconds = Math.max(0, millis) / 1000;
        return String.format(Locale.ROOT, "[%02d:%02d] ", seconds / 60, seconds % 60);
    }

    private static List<VoiceDraft.Evidence> evidence(JSONArray items) throws JSONException {
        List<VoiceDraft.Evidence> result = new ArrayList<>();
        if (items == null) return result;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            String summary = (text(item, "label") + "  " + text(item, "value")).trim();
            String quote = text(item, "quote");
            if (!summary.isEmpty() && !quote.isEmpty()) {
                result.add(new VoiceDraft.Evidence(summary, time(item.optLong("atMs")) + quote));
            }
        }
        return result;
    }

    private static List<String> transcript(JSONArray items) throws JSONException {
        List<String> result = new ArrayList<>();
        if (items == null) return result;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            String role = switch (text(item, "role").toLowerCase(Locale.ROOT)) {
                case "doctor" -> "의사";
                case "patient" -> "환자";
                case "manager" -> "매니저";
                case "nurse" -> "간호사";
                default -> "화자 미확인";
            };
            result.add(time(item.optLong("startMs")) + role + "  " + text(item, "text"));
        }
        return result;
    }
}
