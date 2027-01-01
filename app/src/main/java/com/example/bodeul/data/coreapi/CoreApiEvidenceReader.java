package com.example.bodeul.data.coreapi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.CompanionSessionArtifact;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;

/** 원본 URL을 노출하지 않고, 열 때마다 Core에서 첨부 동의를 확인한다. */
public final class CoreApiEvidenceReader {
    public record Image(Bitmap bitmap, int pages) {}
    private static final int MAX_EDGE = 1800;
    private final CoreApiAuthenticatedClient client;
    private final File cache;

    public CoreApiEvidenceReader(Context context) {
        client = new CoreApiAuthenticatedClient(context);
        cache = context.getCacheDir();
    }

    public void load(String sessionId, CompanionSessionArtifact item, int index, RepositoryCallback<Image> callback) {
        if (sessionId == null || item == null || !validId(sessionId) || !validId(item.getId()) || index < 0) {
            callback.onError("첨부 자료를 찾을 수 없습니다. 목록을 다시 확인해 주세요.");
            return;
        }
        client.execute((token, check) -> {
            String path = "/api/companion-sessions/" + sessionId + "/artifacts/" + item.getId();
            byte[] bytes = client.requestAttachment(path, token, check);
            if (bytes.length != item.getSizeBytes()) throw new IOException("첨부 크기 불일치");
            if ("application/pdf".equals(item.getContentType())) return page(bytes, index);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (opts.outWidth < 1 || opts.outHeight < 1 || opts.outWidth > 32000 || opts.outHeight > 32000) {
                throw new IOException("이미지 크기 오류");
            }
            opts.inJustDecodeBounds = false;
            opts.inSampleSize = 1;
            while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > MAX_EDGE) opts.inSampleSize *= 2;
            Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (bitmap == null) throw new IOException("이미지 읽기 오류");
            return new Image(bitmap, 1);
        }, callback, "첨부 자료를 열지 못했습니다. 권한을 확인하고 다시 시도해 주세요.", "동행 증빙 확인");
    }

    private static boolean validId(String id) {
        if (id == null || id.length() != 36) return false;
        try {
            return UUID.fromString(id).toString().equalsIgnoreCase(id);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private Image page(byte[] bytes, int index) throws IOException {
        // PdfRenderer는 탐색 가능한 파일이 필요하다. 원본을 쓰기 전에 경로부터 제거한다.
        File tmp = File.createTempFile("guide-page-", ".tmp", cache);
        try (FileOutputStream out = new FileOutputStream(tmp);
             ParcelFileDescriptor input = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)) {
            if (!tmp.delete()) throw new IOException("임시 파일 정리 실패");
            out.write(bytes);
            try (PdfRenderer pdf = new PdfRenderer(input);
                 PdfRenderer.Page page = pdf.openPage(index)) {
                int size = Math.max(page.getWidth(), page.getHeight());
                if (size < 1) throw new IOException("페이지 크기 오류");
                float scale = (float) MAX_EDGE / size;
                Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(page.getWidth() * scale)),
                        Math.max(1, Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(android.graphics.Color.WHITE);
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return new Image(bitmap, pdf.getPageCount());
            }
        } finally {
            if (tmp.exists()) tmp.delete();
        }
    }
}
