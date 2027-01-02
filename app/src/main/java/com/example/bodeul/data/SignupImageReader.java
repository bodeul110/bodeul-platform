package com.example.bodeul.data;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** 가입·매니저 증빙 및 접수표를 용도별로 축소해 읽는다. 원본을 저장하거나 업로드하지 않는다. */
public final class SignupImageReader {

    private SignupImageReader() {}

    public static Bitmap read(ContentResolver resolver, Uri uri) throws IOException {
        return read(resolver, uri, 768, false);
    }

    public static Bitmap readTicket(ContentResolver resolver, Uri uri) throws IOException {
        return read(resolver, uri, 1600, true);
    }

    private static Bitmap read(ContentResolver resolver, Uri uri, int maxEdge, boolean software) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || !ManagerDocumentUploadPolicy.isAllowedContentType(resolver.getType(uri))) {
            throw new IOException("허용되지 않은 이미지 형식");
        }
        byte[] data;
        try (InputStream in = resolver.openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("이미지를 열 수 없음");
            // 공급자가 반환한 파일 크기만 믿지 않고 실제로 읽은 크기를 제한한다.
            byte[] buffer = new byte[16384];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > ManagerDocumentUploadPolicy.MAX_FILE_SIZE_BYTES) {
                    throw new IOException("이미지 크기 초과");
                }
                out.write(buffer, 0, count);
            }
            data = out.toByteArray();
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        int edge = Math.max(options.outWidth, options.outHeight);
        if (!ManagerDocumentUploadPolicy.isAllowedContentType(options.outMimeType)
                || Math.min(options.outWidth, options.outHeight) < 1 || edge > 32768) {
            throw new IOException("지원하지 않는 이미지");
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (edge > maxEdge * options.inSampleSize) options.inSampleSize *= 2;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data)),
                    (decoder, info, source) -> {
                        if (software) decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetSampleSize(options.inSampleSize);
                    });
        }
        return decodeLegacy(data, options);
    }

    // API 24~27에는 ImageDecoder가 없다. 가입 검수만을 위해 AndroidX 의존성을 추가하지 않는다.
    @android.annotation.SuppressLint("ExifInterface")
    private static Bitmap decodeLegacy(byte[] data, BitmapFactory.Options options) throws IOException {
        Bitmap result = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (result == null) throw new IOException("이미지 해석 실패");
        if (!"image/jpeg".equals(options.outMimeType)) return result;

        android.media.ExifInterface exif = new android.media.ExifInterface(new ByteArrayInputStream(data));
        Matrix matrix = new Matrix();
        switch (exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)) {
            case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL: matrix.setScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL: matrix.setScale(1, -1); break;
            case android.media.ExifInterface.ORIENTATION_TRANSPOSE: matrix.setRotate(90); matrix.postScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_TRANSVERSE: matrix.setRotate(-90); matrix.postScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_90: matrix.setRotate(90); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_180: matrix.setRotate(180); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_270: matrix.setRotate(-90); break;
            default: return result;
        }
        return Bitmap.createBitmap(result, 0, 0, result.getWidth(), result.getHeight(), matrix, true);
    }
}
