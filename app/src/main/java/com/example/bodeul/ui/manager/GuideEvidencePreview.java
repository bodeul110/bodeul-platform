package com.example.bodeul.ui.manager;

import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.coreapi.CoreApiEvidenceReader;
import com.example.bodeul.domain.model.CompanionSessionArtifact;
import com.example.bodeul.ui.common.DetailViews;

/** 원본은 파일 공유나 외부 앱 호출 없이 현재 화면에서만 렌더링한다. */
final class GuideEvidencePreview {
    private final CoreApiEvidenceReader reader;
    private final String session;
    private final CompanionSessionArtifact artifact;
    private final ImageView picture;
    private final TextView status;
    private final Button retry;
    private final Button previous;
    private final Button next;
    private int page;
    private int generation;

    GuideEvidencePreview(LinearLayout parent, String session, CompanionSessionArtifact artifact, int description) {
        reader = new CoreApiEvidenceReader(parent.getContext());
        this.session = session;
        this.artifact = artifact;
        picture = new androidx.appcompat.widget.AppCompatImageView(parent.getContext());
        picture.setAdjustViewBounds(true);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setContentDescription(parent.getContext().getString(description));
        picture.setSaveEnabled(false);
        parent.addView(picture, -1, -2);
        status = DetailViews.text(parent, "", R.style.FinalSettingsValue);
        retry = DetailViews.action(parent, R.string.step_records_reopen, () -> load(page));
        previous = DetailViews.action(parent, R.string.step_records_previous, () -> load(page - 1));
        next = DetailViews.action(parent, R.string.step_records_next, () -> load(page + 1));
        picture.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { load(0); }
            @Override public void onViewDetachedFromWindow(View v) {
                generation++;
                picture.setImageDrawable(null);
            }
        });
        if (picture.isAttachedToWindow()) load(0);
    }

    private void load(int index) {
        page = index;
        int current = ++generation;
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.step_records_loading);
        picture.setImageDrawable(null);
        previous.setVisibility(View.GONE);
        next.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
        reader.load(session, artifact, index, new RepositoryCallback<>() {
            @Override public void onSuccess(CoreApiEvidenceReader.Image result) {
                if (generation != current || !picture.isAttachedToWindow()) {
                    result.bitmap().recycle();
                    return;
                }
                picture.setImageBitmap(result.bitmap());
                status.setVisibility(result.pages() == 1 ? View.GONE : View.VISIBLE);
                status.setText(status.getContext().getString(R.string.step_records_page, index + 1, result.pages()));
                previous.setVisibility(index > 0 ? View.VISIBLE : View.GONE);
                next.setVisibility(index + 1 < result.pages() ? View.VISIBLE : View.GONE);
            }

            @Override public void onError(String error) {
                if (generation != current || !picture.isAttachedToWindow()) return;
                status.setText(error);
                retry.setVisibility(View.VISIBLE);
            }
        });
    }
}
