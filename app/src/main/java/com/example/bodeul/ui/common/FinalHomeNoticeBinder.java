package com.example.bodeul.ui.common;

import android.content.Context;
import android.graphics.Matrix;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.ui.home.ClientHomeNotice;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.List;
import java.util.function.Consumer;

/** 홈 카드와 보들백서 목록의 원본 이미지와 크롭을 동일하게 유지한다. */
public final class FinalHomeNoticeBinder {
    private FinalHomeNoticeBinder() { }

    public static void bind(Context context, LinearLayout container, List<ClientHomeNotice> notices) {
        bind(context, container, notices, notice -> new MaterialAlertDialogBuilder(context)
                .setTitle(notice.getTitleResId()).setMessage(notice.getBodyResId())
                .setPositiveButton(R.string.permission_guide_confirm, null).show());
    }

    public static void bind(Context context, LinearLayout container, List<ClientHomeNotice> notices,
            Consumer<ClientHomeNotice> open) {
        container.removeAllViews();
        for (ClientHomeNotice notice : notices) {
            View row = LayoutInflater.from(context).inflate(R.layout.item_final_home_notice, container, false);
            ImageView image = row.findViewById(R.id.imageNoticeBanner);
            image.setImageResource(notice.getBannerBackgroundResId());
            applyOriginalImageCrop(image, notice.getBannerBackgroundResId());
            ((TextView) row.findViewById(R.id.textNoticeTitle)).setText(notice.getTitleResId());
            ((TextView) row.findViewById(R.id.textNoticeEyebrow)).setText(notice.getEyebrowResId());
            row.setOnClickListener(view -> open.accept(notice));
            if (container.getChildCount() > 0) {
                ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin =
                        Math.round(25 * context.getResources().getDisplayMetrics().density);
            }
            container.addView(row);
        }
    }

    private static void applyOriginalImageCrop(ImageView image, int imageId) {
        if (imageId != R.drawable.bodeul_final_home_article_2
                && imageId != R.drawable.bodeul_final_home_article_4
                && imageId != R.drawable.bodeul_final_home_article_7) return;
        image.setScaleType(ImageView.ScaleType.MATRIX);
        // 자산을 다시 자르지 않고 원본 Figma의 위치와 배율로 표시한다.
        image.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            if (imageId == R.drawable.bodeul_final_home_article_2) crop(image, 1.3721f, 1.3721f, -.1861f, -.0128f);
            else if (imageId == R.drawable.bodeul_final_home_article_4) crop(image, 1.9714f, 1.3143f, -.2426f, -.1571f);
            else crop(image, 1.499f, 1f, -.428f, 0);
        });
    }

    private static void crop(ImageView image, float width, float height, float left, float top) {
        Matrix matrix = new Matrix();
        matrix.setScale(image.getWidth() * width / image.getDrawable().getIntrinsicWidth(),
                image.getHeight() * height / image.getDrawable().getIntrinsicHeight());
        matrix.postTranslate(image.getWidth() * left, image.getHeight() * top);
        image.setImageMatrix(matrix);
    }
}
