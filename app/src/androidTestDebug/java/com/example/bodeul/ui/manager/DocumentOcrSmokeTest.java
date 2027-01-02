package com.example.bodeul.ui.manager;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.widget.EditText;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.espresso.Espresso;
import androidx.test.espresso.ViewAction;
import androidx.test.espresso.matcher.RootMatchers;
import androidx.test.espresso.matcher.ViewMatchers;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.debug.ManagerGuidePreviewActivity;
import com.example.bodeul.debug.WindowSettled;
import com.google.android.gms.tasks.Tasks;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class DocumentOcrSmokeTest {
    @Test public void onlyIntegratedDevelopmentVariantIncludesReader() {
        assertEquals(BuildConfig.INTEGRATED_PREVIEW, KoreanDocumentReader.available());
    }

    @Test public void retryDoesNotReplaceInputEvenWhenItWasCleared() {
        var intent = ManagerGuidePreviewActivity.createIntent(ApplicationProvider.getApplicationContext(), "RECEPTION_QUEUE");
        try (var screen = ActivityScenario.<ManagerGuidePreviewActivity>launch(intent)) {
            var field = new java.util.concurrent.atomic.AtomicReference<EditText>();
            var status = new java.util.concurrent.atomic.AtomicReference<android.widget.TextView>();
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            var pending = new com.google.android.gms.tasks.TaskCompletionSource<String>();
            screen.onActivity(owner -> {
                var body = new android.widget.LinearLayout(owner);
                status.set(new android.widget.TextView(owner));
                field.set(new EditText(owner));
                body.addView(status.get());
                body.addView(field.get());
                new DocumentSuggestion<String>(status.get(), R.string.guide_ticket_photo_manual, () -> true,
                        () -> calls.incrementAndGet() == 1
                                ? Tasks.forException(new IllegalStateException()) : pending.getTask(),
                        field.get()::setText, field.get());
            });
            WindowSettled.await();
            screen.onActivity(owner -> {
                var view = status.get();
                assertEquals(owner.getString(R.string.guide_reader_unavailable), view.getText().toString());
                var retry = ((android.widget.LinearLayout) view.getParent()).getChildAt(1);
                assertEquals(android.view.View.VISIBLE, retry.getVisibility());
                retry.performClick();
                assertEquals(2, calls.get());
                assertEquals(android.view.View.GONE, retry.getVisibility());
                field.get().setText("0512");
                field.get().setText("");
                pending.setResult("0511");
            });
            WindowSettled.await();
            screen.onActivity(owner -> {
                assertEquals("", field.get().getText().toString());
                assertEquals(owner.getString(R.string.guide_ticket_photo_manual), status.get().getText().toString());
            });
        }
    }

    @Test public void syntheticKoreanReceiptUsesPrintedNumberNotWaitingPeople() throws Exception {
        org.junit.Assume.assumeTrue(KoreanDocumentReader.available());
        Bitmap sample = render("수 납", "0511", "대기인수 : 007 명");
        try {
            ReceptionTicket ticket = Tasks.await(KoreanDocumentReader.read(sample, ReceptionTicket::fromPrint), 40, TimeUnit.SECONDS);
            assertNotNull(ticket);
            assertEquals("0511", ticket.queue());
            assertTrue(ticket.minutes().isEmpty());
        } finally { sample.recycle(); }
    }

    @Test public void syntheticPrescriptionProposesOnlyNamedDose() throws Exception {
        org.junit.Assume.assumeTrue(KoreanDocumentReader.available());
        Bitmap sample = render("신규 처방 약", "연습약 20mg", "합계 2000원");
        try {
            var lines = Tasks.await(KoreanDocumentReader.read(sample, PrescriptionLines::extract), 40, TimeUnit.SECONDS);
            assertNotNull(lines);
            assertEquals(java.util.Collections.singletonList("연습약 20mg"), lines);
        } finally { sample.recycle(); }
    }

    @Test public void automaticFocusAllowsSuggestionButUserCanCorrectItBeforeApplying() {
        org.junit.Assume.assumeTrue(KoreanDocumentReader.available());
        var applied = new java.util.concurrent.atomic.AtomicReference<ReceptionTicket>();
        var intent = ManagerGuidePreviewActivity.createIntent(ApplicationProvider.getApplicationContext(), "RECEPTION_QUEUE");
        try (var screen = ActivityScenario.<ManagerGuidePreviewActivity>launch(intent)) {
            WindowSettled.await();
            var active = new java.util.concurrent.atomic.AtomicReference<android.app.Dialog>();
            screen.onActivity(owner -> {
                var sheet = TicketPhotoReview.create(owner, render("수 납", "0511", "대기인수 : 007 명"), applied::set);
                active.set(sheet);
                sheet.show();
                sheet.getWindow().setLayout(-1, -1);
                sheet.findViewById(R.id.ticketPhotoQueue).requestFocusFromTouch();
            });
            try {
                awaitCandidate(R.id.ticketPhotoQueue, "0511");
                assertNull(applied.get());
                screen.onActivity(owner -> {
                    var sheet = active.get();
                    assertEquals("", ((EditText) sheet.findViewById(R.id.ticketPhotoWait)).getText().toString());
                    ((EditText) sheet.findViewById(R.id.ticketPhotoQueue)).setText("0512");
                    ((EditText) sheet.findViewById(R.id.ticketPhotoWait)).setText("15");
                    sheet.findViewById(R.id.ticketPhotoApply).performClick();
                });
                assertEquals("0512", applied.get().queue());
                assertEquals("15", applied.get().minutes());
            } finally {
                screen.onActivity(owner -> active.get().dismiss());
            }
        }
    }

    static void awaitCandidate(int target, String expected) {
        Espresso.onView(ViewMatchers.withId(R.id.stepRecordContent))
                .inRoot(RootMatchers.isDialog()).perform(new ViewAction() {
                    @Override public String getDescription() { return "합성 문서 후보 표시 대기"; }
                    @Override public org.hamcrest.Matcher<android.view.View> getConstraints() {
                        return ViewMatchers.isAssignableFrom(android.view.ViewGroup.class);
                    }
                    @Override public void perform(androidx.test.espresso.UiController controller, android.view.View view) {
                        long deadline = android.os.SystemClock.uptimeMillis() + 15000;
                        do {
                            EditText field = view.findViewById(target);
                            if (field != null && expected.contentEquals(field.getText())) return;
                            controller.loopMainThreadForAtLeast(80);
                        } while (android.os.SystemClock.uptimeMillis() < deadline);
                        fail("합성 문서 후보가 준비되지 않았습니다.");
                    }
                });
    }

    static Bitmap render(String... rows) {
        Bitmap result = Bitmap.createBitmap(920, 132 * rows.length + 54, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(74);
        paint.setColor(Color.BLACK);
        int y = 108;
        for (String line : rows) {
            canvas.drawText(line, 68, y, paint);
            y += 132;
        }
        return result;
    }
}
