package com.example.bodeul.ui.report;

import static org.junit.Assert.*;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.data.ReportExportAccess;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.*;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

@RunWith(AndroidJUnit4.class)
public class FinalReportPdfTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final ContentResolver resolver = context.getContentResolver();
    private boolean signedIn = true;
    private Runnable changed;
    private Uri shared;
    private final ReportExportAccess access = new ReportExportAccess() {
        @Override public boolean isCurrent(String uid) { return signedIn && "test".equals(uid); }
        @Override public Runnable watchAccount(String uid, Runnable onChange) {
            assertNull(changed);
            changed = onChange;
            return () -> changed = null;
        }
        @Override public void verifyPatient(String uid, String patientId, RepositoryCallback<Boolean> callback) {
            throw new AssertionError("PDF 읽기 경로에서 리포트를 다시 조회하지 않습니다.");
        }
    };

    @After public void closeShare() {
        if (shared != null) ReportShareProvider.revoke(context, shared);
        assertNull(changed);
    }

    @Test public void distinctApplicationOpensOnlyTheSharedSyntheticPdfReadOnly() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent send = share(FinalReportPdf.render(context, content("합성 리포트", "테스트 화면입니다.")));
        send.setClassName(instrumentation.getContext().getPackageName(), SyntheticPdfReaderActivity.class.getName());
        var received = new java.util.concurrent.atomic.AtomicReference<androidx.activity.result.ActivityResult>();
        var done = new java.util.concurrent.CountDownLatch(1);
        try (var caller = androidx.test.core.app.ActivityScenario.launch(
                com.example.bodeul.debug.BookingFigmaPreviewActivity.class)) {
            caller.onActivity(a -> a.getActivityResultRegistry().register("pdf-reader",
                    new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
                        received.set(result);
                        done.countDown();
                    }).launch(send));
            assertTrue("다른 앱이 응답하지 않았습니다.", done.await(15, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(android.app.Activity.RESULT_OK, received.get().getResultCode());
            Intent result = received.get().getData();
            assertNotNull(result);
            assertTrue(result.getIntExtra("pages", 0) > 0);
            assertTrue(result.getIntExtra("reader", -1) > 0);
            assertNotEquals(android.os.Process.myUid(), result.getIntExtra("reader", -1));
        }
    }

    @Test public void confirmedReportIsReadableAndSharedReadOnly() throws Exception {
        byte[] pdf = FinalReportPdf.render(context, content("검사 결과를 확인했습니다.", "귀가를 도왔습니다."));
        Intent send = share(pdf);
        assertEquals(Intent.ACTION_SEND, send.getAction());
        assertEquals("application/pdf", send.getType());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.getFlags());
        assertEquals(1, send.getClipData().getItemCount());
        assertEquals(shared, send.getExtras().get(Intent.EXTRA_STREAM));
        assertFalse(send.hasExtra(Intent.EXTRA_TEXT));
        assertFalse(ReportExportController.isWritableDocument(context, shared));
        assertFalse(ReportExportController.isWritableDocument(context, Uri.parse("file:///report.pdf")));
        assertEquals("application/pdf", resolver.getType(shared));
        try (Cursor cursor = resolver.query(shared, null, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(context.getString(R.string.final_report_pdf_name),
                    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)));
            assertEquals(pdf.length, cursor.getLong(cursor.getColumnIndexOrThrow(OpenableColumns.SIZE)));
        }
        assertReadablePages(1);
        assertBlocked(shared, "rw");
        assertBlocked(shared, "w");
        assertBlocked(shared.buildUpon().appendPath("other").build(), "r");
        capture("report", pdf);
    }

    @Test public void longKoreanTextSpansReadablePagesWithoutLiveFallback() throws Exception {
        StringBuilder lines = new StringBuilder();
        for (int i = 1; i <= 100; i++) {
            lines.append(String.format(Locale.ROOT, "문단%03d: 줄바꿈이 있는 한글 진료 메모입니다.\n", i));
        }
        FinalReportPdf.Content data = content(lines + "마지막 문장입니다.", "");
        assertNull(data.journal());
        byte[] pdf = FinalReportPdf.render(context, data);
        share(pdf);
        assertReadablePages(3);
        capture("long-report", pdf);
    }

    @Test public void replacingShareAndSigningOutInvalidateOldGrants() throws Exception {
        byte[] pdf = FinalReportPdf.render(context, content("진료 기록", "퇴실했습니다."));
        share(pdf);
        Uri previous = shared;
        share(pdf);
        assertNotEquals(previous, shared);
        assertBlocked(previous, "r");
        assertReadablePages(1);
        signedIn = false;
        assertBlocked(shared, "r");
        changed.run();
        assertNull(changed);
        signedIn = true;
        assertBlocked(shared, "r");
    }

    private Intent share(byte[] pdf) {
        Intent send = ReportShareProvider.prepare(context, "test", access, pdf);
        shared = send.getClipData().getItemAt(0).getUri();
        return send;
    }

    private void assertReadablePages(int minimum) throws IOException {
        try (PdfRenderer renderer = new PdfRenderer(resolver.openFileDescriptor(shared, "r"))) {
            assertTrue(renderer.getPageCount() >= minimum);
            for (int i = 0; i < renderer.getPageCount(); i++) {
                try (PdfRenderer.Page page = renderer.openPage(i)) {
                    assertEquals(595, page.getWidth());
                    assertEquals(842, page.getHeight());
                }
            }
        }
    }

    private void assertBlocked(Uri uri, String mode) throws IOException {
        try (ParcelFileDescriptor ignored = resolver.openFileDescriptor(uri, mode)) {
            fail("허용하지 않은 공유 파일 접근");
        } catch (FileNotFoundException | SecurityException expected) {
            // 권한이 없거나 더 이상 유효하지 않은 문서다.
        }
    }

    private FinalReportPdf.Content content(String treatment, String journal) {
        AppointmentRequest request = new AppointmentRequest("request", "patient", "guardian",
                "보들 예시병원", "가정의학과", "2026-11-15 10:30", "NONPUBLIC_PLACE", "NONPUBLIC_NOTE",
                AppointmentStatus.COMPLETED, "manager");
        CompanionSession session = new CompanionSession("session", "request", "manager", 13,
                SessionStatus.COMPLETED, "NONPUBLIC_LIVE", "", "", "", "", true);
        session.applyCompletionState(1794718800000L, journal, "READY", 1, "", 1794718800000L, null);
        SessionReport report = new SessionReport("report", "session", "검진 동행을 마쳤습니다.",
                treatment, "안내문을 받았습니다.", "", "", "", null, "",
                "2026-12-22 10:30", "다음 방문 시 안내문을 지참해 주세요.");
        GuardianReportEntry entry = new GuardianReportEntry(request,
                new User("patient", UserRole.PATIENT, "NONPUBLIC_NAME", "", ""), null, session, report, null);
        GuardianReportCoordinator coordinator = new GuardianReportCoordinator(context,
                new GuardianReportPresentationFormatter(context));
        return FinalReportPdf.Content.from(coordinator.createEntryCardModel(entry), session);
    }

    private void capture(String name, byte[] pdf) throws IOException {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("capturePdf"))) return;
        File directory = new File(context.getExternalFilesDir(null), "final-report-captures");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        try (FileOutputStream stream = new FileOutputStream(new File(directory, name + ".pdf"))) {
            stream.write(pdf);
        }
    }
}
