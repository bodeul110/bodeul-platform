package com.example.bodeul.ui.report;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;

import com.example.bodeul.R;
import com.example.bodeul.data.ReportExportAccess;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 앱 프로세스의 최신 공유 한 건만 제공한다. 기존 채팅 첨부 경로와 공유하지 않는다. */
public final class ReportShareProvider extends ContentProvider {
    static final String MIME = "application/pdf";
    private static final long LIFETIME = TimeUnit.MINUTES.toMillis(5);
    private static volatile Share active;

    private record Share(Uri uri, String name, String uid, ReportExportAccess access,
                         long expiresAt, byte[] pdf, Runnable stopWatching) {
        boolean available(Uri request) {
            return uri.equals(request) && SystemClock.elapsedRealtime() < expiresAt && access.isCurrent(uid);
        }
    }

    static synchronized Intent prepare(Context context, String uid, ReportExportAccess access, byte[] pdf) {
        Context app = context.getApplicationContext();
        if (!access.isCurrent(uid)) throw new IllegalStateException("로그인 정보가 변경되었습니다.");
        if (active != null) revoke(app, active.uri());
        String name = app.getString(R.string.final_report_pdf_name);
        Uri uri = new Uri.Builder().scheme("content").authority(app.getPackageName() + ".reportshare")
                .appendPath(UUID.randomUUID().toString()).appendPath(name).build();
        Runnable stopWatching = access.watchAccount(uid, () -> revoke(app, uri));
        active = new Share(uri, name, uid, access, SystemClock.elapsedRealtime() + LIFETIME, pdf, stopWatching);
        new Handler(Looper.getMainLooper()).postDelayed(() -> revoke(app, uri), LIFETIME);
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(MIME)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(name, uri));
        return send;
    }

    static synchronized void revoke(Context context, Uri uri) {
        if (active != null && active.uri().equals(uri)) {
            Share previous = active;
            active = null;
            previous.stopWatching().run();
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public String getType(Uri uri) {
        Share share = active;
        return share != null && share.available(uri) ? MIME : null;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor result = new MatrixCursor(columns, 1);
        Share share = active;
        if (share != null && share.available(uri)) {
            MatrixCursor.RowBuilder row = result.newRow();
            for (String column : columns) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(share.name());
                else if (OpenableColumns.SIZE.equals(column)) row.add(share.pdf().length);
                else row.add(null);
            }
        }
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Share share = active;
        if (!"r".equals(mode) || share == null || !share.available(uri)) {
            throw new FileNotFoundException();
        }
        try {
            // 일부 PDF 뷰어는 임의 위치 읽기가 필요하다. 빈 파일의 경로를 먼저 지운 뒤
            // 열린 핸들에만 기록해 공유 취소나 프로세스 종료 시 원문 파일이 남지 않게 한다.
            File temp = File.createTempFile("report-", ".tmp", getContext().getCacheDir());
            try (ParcelFileDescriptor reader = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)) {
                try (FileOutputStream output = new FileOutputStream(temp)) {
                    if (!temp.delete()) throw new IOException();
                    output.write(share.pdf());
                }
                if (active != share || !share.available(uri)) throw new FileNotFoundException();
                return ParcelFileDescriptor.dup(reader.getFileDescriptor());
            } finally {
                if (temp.exists()) temp.delete();
            }
        } catch (IOException e) {
            throw new FileNotFoundException();
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
