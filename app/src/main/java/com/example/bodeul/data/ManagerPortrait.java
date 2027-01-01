package com.example.bodeul.data;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.Base64;
import android.widget.ImageView;
import com.example.bodeul.R;
import java.nio.ByteBuffer;

/** 동의한 공개 사진에만 사용하는 고정 크기 픽셀. 문서·원본·외부 주소를 열지 않는다. */
public final class ManagerPortrait {
    private static final int SIDE = 56;
    private static final int SIZE = SIDE * SIDE * 2;

    private ManagerPortrait() {}

    public static String encode(Bitmap source) {
        if (android.os.Build.VERSION.SDK_INT >= 26 && source.getConfig() == Bitmap.Config.HARDWARE) {
            source = source.copy(Bitmap.Config.ARGB_8888, false);
        }
        int side = Math.min(source.getWidth(), source.getHeight());
        int x = (source.getWidth() - side) / 2;
        int y = (source.getHeight() - side) / 2;
        Bitmap square = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(square);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(source, new Rect(x, y, x + side, y + side), new Rect(0, 0, SIDE, SIDE),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteBuffer bytes = ByteBuffer.allocate(SIZE);
        square.copyPixelsToBuffer(bytes);
        return Base64.encodeToString(bytes.array(), Base64.NO_WRAP);
    }

    public static Bitmap decode(String value) {
        if (value == null || value.length() != 8364) return null;
        try {
            byte[] bytes = Base64.decode(value, Base64.NO_WRAP);
            if (bytes.length != SIZE || !value.equals(Base64.encodeToString(bytes, Base64.NO_WRAP))) return null;
            Bitmap bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.RGB_565);
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(bytes));
            return bitmap;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static void bind(ImageView target, String pixels, int insetDp) {
        Bitmap bitmap = decode(pixels);
        int inset = bitmap == null ? Math.round(target.getResources().getDisplayMetrics().density * insetDp) : 0;
        target.setPadding(inset, inset, inset, inset);
        target.setClipToOutline(true);
        target.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (bitmap == null) target.setImageResource(R.drawable.bodeul_final_profile_avatar);
        else target.setImageBitmap(bitmap);
    }
}
