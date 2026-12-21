package com.example.bodeul.ui.report;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.bodeul.R;
import com.example.bodeul.data.ReportExportAccess;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.GuardianReportEntry;
import com.example.bodeul.domain.model.User;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** 파일 선택 전의 화면 데이터를 재사용하지 않고, 기존 리포트 조회가 다시 성공해야 내보낸다. */
final class ReportExportController {
    record Request(ReportExportTarget target, @Nullable Uri destination) { }

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AppCompatActivity activity;
    private final ReportExportAccess access;
    private final Consumer<Request> reload;
    private final Runnable denied;
    private final LinearLayout actions;
    private final Button save;
    private final Button share;
    private final ActivityResultLauncher<String> createDocument;
    private AlertDialog confirmation;
    private ReportExportTarget visible;
    private ReportExportTarget picking;
    private volatile int generation;

    ReportExportController(AppCompatActivity activity, ReportExportAccess access,
            Consumer<Request> reload, Runnable denied) {
        this.activity = activity;
        this.access = access;
        this.reload = reload;
        this.denied = denied;
        actions = activity.findViewById(R.id.finalReportActions);
        save = activity.findViewById(R.id.buttonFinalReportSave);
        share = activity.findViewById(R.id.buttonFinalReportShare);
        createDocument = activity.registerForActivityResult(
                new ActivityResultContracts.CreateDocument(ReportShareProvider.MIME), this::documentResult);
        save.setOnClickListener(v -> confirm(true));
        share.setOnClickListener(v -> confirm(false));
    }

    boolean pickingDocument() {
        return picking != null;
    }

    void reset() {
        generation++;
        visible = null;
        actions.setVisibility(View.GONE);
        if (confirmation != null) confirmation.dismiss();
    }

    void bind(User user, GuardianReportEntry entry, GuardianReportEntryCardModel model,
            @Nullable Request request) {
        ReportExportTarget target = model.isFinalReportReady() ? ReportExportTarget.from(user, entry) : null;
        if (target == null || !access.isCurrent(target.uid())) {
            if (request != null) denied.run();
            return;
        }
        if (request != null && !request.target().equals(target)) {
            denied.run();
            return;
        }
        int ticket = generation;
        // 소유자 확인은 파일 기능 전용이다. 최초 조회가 허용된 본문은 먼저 읽을 수 있다.
        access.verifyPatient(target.uid(), target.patientId(), new RepositoryCallback<Boolean>() {
            @Override public void onSuccess(Boolean owner) {
                if (!current(ticket)) return;
                if (!Boolean.TRUE.equals(owner) || !access.isCurrent(target.uid())) {
                    if (request != null) denied.run();
                    return;
                }
                if (request == null) {
                    showActions(target);
                    return;
                }
                FinalReportPdf.Content content = FinalReportPdf.Content.from(model, entry.getSession());
                IO.execute(() -> render(ticket, request, content));
            }

            @Override public void onError(String ignored) {
                if (request != null && current(ticket)) denied.run();
            }
        });
    }

    private void showActions(ReportExportTarget target) {
        visible = target;
        actions.setVisibility(View.VISIBLE);
        activity.findViewById(R.id.finalReportScroll).setVisibility(View.VISIBLE);
        activity.findViewById(R.id.progressFinalReport).setVisibility(View.GONE);
        activity.findViewById(R.id.buttonFinalReportRefresh).setEnabled(true);
    }

    private void confirm(boolean saving) {
        ReportExportTarget target = visible;
        if (target == null || picking != null || confirmation != null) return;
        if (!access.isCurrent(target.uid())) {
            denied.run();
            return;
        }
        confirmation = new MaterialAlertDialogBuilder(activity, R.style.ThemeOverlay_Bodeul_FinalAuthDialog)
                .setTitle(saving ? R.string.final_report_save : R.string.final_report_share)
                .setMessage(saving ? R.string.final_report_save_notice : R.string.final_report_share_notice)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(saving ? R.string.final_report_choose_location : R.string.final_report_choose_recipient,
                        (dialog, which) -> {
                            if (visible != target) return;
                            if (!access.isCurrent(target.uid())) {
                                denied.run();
                            } else if (saving) {
                                chooseDocument(target);
                            } else {
                                reload.accept(new Request(target, null));
                            }
                        })
                .setOnDismissListener(dialog -> confirmation = null)
                .show();
    }

    private void chooseDocument(ReportExportTarget target) {
        picking = target;
        try {
            createDocument.launch(activity.getString(R.string.final_report_pdf_name));
        } catch (RuntimeException unavailable) {
            picking = null;
            message(R.string.final_report_save_failed);
        }
    }

    private void documentResult(@Nullable Uri uri) {
        ReportExportTarget selected = picking;
        picking = null;
        if (uri == null) {
            reload.accept(null);
        } else if (selected == null) {
            // 프로세스가 재생성된 경우 다른 계정에서 선택한 문서일 수 있다.
            message(R.string.final_report_export_interrupted);
            reload.accept(null);
        } else if (!isWritableDocument(activity, uri)) {
            message(R.string.final_report_save_failed);
            reload.accept(null);
        } else {
            reload.accept(new Request(selected, uri));
        }
    }

    static boolean isWritableDocument(Context context, Uri uri) {
        return ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                && uri.getAuthority() != null
                && !uri.getAuthority().startsWith(context.getPackageName() + ".")
                && context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private void render(int ticket, Request request, FinalReportPdf.Content content) {
        if (ticket != generation) return;
        Context app = activity.getApplicationContext();
        byte[] pdf;
        try {
            pdf = FinalReportPdf.render(app, content);
        } catch (IOException | RuntimeException failure) {
            main.post(() -> finish(ticket, request, null, R.string.final_report_export_failed));
            return;
        }
        if (request.destination() == null) {
            main.post(() -> finish(ticket, request, pdf, 0));
            return;
        }
        if (!canWrite(ticket, request)) return;
        try (OutputStream output = app.getContentResolver().openOutputStream(request.destination(), "wt")) {
            if (output == null) throw new IOException();
            if (!canWrite(ticket, request)) return;
            output.write(pdf);
        } catch (IOException | RuntimeException failure) {
            main.post(() -> finish(ticket, request, null, R.string.final_report_save_failed));
            return;
        }
        main.post(() -> finish(ticket, request, null, R.string.final_report_saved));
    }

    private boolean canWrite(int ticket, Request request) {
        if (ticket != generation) return false;
        if (access.isCurrent(request.target().uid())) return true;
        main.post(() -> {
            if (current(ticket)) denied.run();
        });
        return false;
    }

    private void finish(int ticket, Request request, @Nullable byte[] pdf, int messageId) {
        if (!current(ticket)) return;
        if (!access.isCurrent(request.target().uid())) {
            denied.run();
            return;
        }
        showActions(request.target());
        if (pdf == null) {
            message(messageId);
            return;
        }
        Intent send = null;
        try {
            send = ReportShareProvider.prepare(activity, request.target().uid(), access, pdf);
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.final_report_share)));
        } catch (RuntimeException unavailable) {
            if (send != null) ReportShareProvider.revoke(activity, send.getClipData().getItemAt(0).getUri());
            message(R.string.final_report_share_failed);
        }
    }

    private boolean current(int ticket) {
        return ticket == generation && !activity.isFinishing() && !activity.isDestroyed();
    }

    private void message(int text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
