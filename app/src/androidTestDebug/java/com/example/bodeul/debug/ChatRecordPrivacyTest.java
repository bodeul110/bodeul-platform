package com.example.bodeul.debug;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.SessionStepNotes;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.manager.GuideRecordDialog;

import org.junit.Test;

import java.util.HashMap;

public final class ChatRecordPrivacyTest {
    @Test public void onlyManagerCanSeeSupportNotesEvenWhenIncludedInTheResponse() {
        var request = new AppointmentRequest("a", "patient", "guardian", "병원",
                "", "", "", "", AppointmentStatus.IN_PROGRESS, "manager");
        var session = new CompanionSession("s", "a", "manager", 1,
                SessionStatus.MEETING, "", "", "", "", "", false);
        var notes = new HashMap<String, String>();
        notes.put("CONSULTATION_SUPPORT", "매니저 전용 기록");
        notes.put("LEGACY_CORE_CONSULTATION", "과거 원문");
        notes.put("CONSULTATION_SUMMARY", "공유용 요약");
        session.setStepNotes(new SessionStepNotes(notes, null, "", 0));

        try (var screen = ActivityScenario.launch(BookingFigmaPreviewActivity.class)) {
            screen.onActivity(activity -> {
                for (UserRole role : new UserRole[]{UserRole.PATIENT, UserRole.GUARDIAN, UserRole.MANAGER}) {
                    LinearLayout panel = new LinearLayout(activity);
                    GuideRecordDialog.bindReadOnly(panel, 6, request, session, role);
                    assertTrue(contains(panel, "공유용 요약"));
                    assertEquals(role == UserRole.MANAGER, contains(panel, "매니저 전용 기록"));
                    assertEquals(role == UserRole.MANAGER, contains(panel, "과거 원문"));
                }
            });
        }
    }

    private static boolean contains(View view, String text) {
        if (view instanceof TextView label) return label.getText().toString().contains(text);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (contains(group.getChildAt(i), text)) return true;
            }
        }
        return false;
    }
}
