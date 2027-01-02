package com.example.bodeul.ui.report;

import android.app.Activity;
import android.content.Intent;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;

import java.io.IOException;

/** 외부 메일·저장소를 사용하지 않고 실제 앱 간 URI 권한 전송만 검사한다. */
public final class SyntheticPdfReaderActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        try {
            Intent request = getIntent();
            if (!"com.example.bodeul".equals(getCallingPackage()) || !Intent.ACTION_SEND.equals(request.getAction())
                    || !"application/pdf".equals(request.getType()) || request.getClipData() == null
                    || request.getClipData().getItemCount() != 1) return;
            Uri file = request.getClipData().getItemAt(0).getUri();
            if (file == null || !"content".equals(file.getScheme())
                    || !"com.example.bodeul.reportshare".equals(file.getAuthority())) return;
            int pages;
            try (var descriptor = getContentResolver().openFileDescriptor(file, "r")) {
                if (descriptor == null) return;
                try (var renderer = new PdfRenderer(descriptor)) {
                    pages = renderer.getPageCount();
                    if (pages < 1) return;
                    try (var page = renderer.openPage(0)) {
                        if (page.getWidth() != 595 || page.getHeight() != 842) return;
                    }
                }
            }
            try (var ignored = getContentResolver().openFileDescriptor(file, "rw")) {
                return;
            } catch (SecurityException | java.io.FileNotFoundException denied) {
                setResult(RESULT_OK, new Intent().putExtra("pages", pages).putExtra("reader", Process.myUid()));
            }
        } catch (IOException | RuntimeException unreadable) {
            setResult(RESULT_CANCELED);
        } finally {
            finish();
        }
    }
}
