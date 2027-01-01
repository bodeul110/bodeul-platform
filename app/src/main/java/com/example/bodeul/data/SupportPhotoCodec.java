package com.example.bodeul.data;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import com.example.bodeul.domain.model.SupportPhoto;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

public final class SupportPhotoCodec {
    private SupportPhotoCodec() { }

    public static SupportPhoto read(ContentResolver resolver, Uri uri) throws IOException {
        Bitmap image = SignupImageReader.read(resolver, uri);
        try {
            // 디코딩한 픽셀만 새 JPEG로 만들어 촬영 위치·기기 등 원본 메타데이터가 전송되지 않게 한다.
            for (int quality : new int[]{82, 67, 51, 36}) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                if (image.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() <= SupportPhoto.MAX_BYTES) {
                    return SupportPhoto.fromJpeg(out.toByteArray());
                }
            }
            throw new IOException("이미지 크기를 줄일 수 없습니다.");
        } finally {
            image.recycle();
        }
    }

    public static Bitmap decode(SupportPhoto photo) {
        byte[] bytes = photo.bytes();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (!"image/jpeg".equals(bounds.outMimeType) || Math.min(bounds.outHeight, bounds.outWidth) < 1
                || Math.max(bounds.outHeight, bounds.outWidth) > 768) return null;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }
}
