package com.example.bodeul.data;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** 미리보기 원본을 정사각형으로 자르고 위치·촬영 정보가 없는 JPEG로 다시 만든다. */
public final class ProfileThumbnail {
    public static final int MAX_BYTES = 48 * 1024;
    private static final int SIDE = 200;

    private ProfileThumbnail() {}

    public static byte[] encode(Bitmap input) throws IOException {
        int shortEdge = Math.min(input.getWidth(), input.getHeight());
        Bitmap center = Bitmap.createBitmap(input, (input.getWidth() - shortEdge) / 2,
                (input.getHeight() - shortEdge) / 2, shortEdge, shortEdge);
        int edge = Math.min(shortEdge, SIDE);
        Bitmap square = Bitmap.createScaledBitmap(center, edge, edge, true);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!square.compress(Bitmap.CompressFormat.JPEG, 80, output) || output.size() > MAX_BYTES) {
            throw new IOException("사진 크기를 줄일 수 없습니다.");
        }
        return output.toByteArray();
    }

    public static Bitmap decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (!"image/jpeg".equals(bounds.outMimeType) || bounds.outWidth < 1
                || bounds.outWidth != bounds.outHeight || bounds.outWidth > SIDE) return null;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
    }
}
