package com.example.bodeul.ui.manager;

import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.bodeul.R;
import com.example.bodeul.data.guide.HospitalRouteVideoSource;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class ManagerGuideVideoAdapter extends RecyclerView.Adapter<ManagerGuideVideoAdapter.Holder> {
    private final List<Clip> clips;
    private final Executor worker;
    private final Consumer<Clip> onPlay;

    ManagerGuideVideoAdapter(List<Clip> clips, Executor worker, Consumer<Clip> onPlay) {
        this.clips = clips;
        this.worker = worker;
        this.onPlay = onPlay;
    }

    @Override public int getItemCount() { return clips.size(); }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        View card = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_guide_video, parent, false);
        var params = (RecyclerView.LayoutParams) card.getLayoutParams();
        RecyclerView recycler = (RecyclerView) parent;
        int width = recycler.getLayoutManager().getWidth();
        int peek = clips.size() > 1 ? Math.round(42 * parent.getResources().getDisplayMetrics().density)
                : parent.getPaddingEnd();
        int available = width - parent.getPaddingStart() - peek;
        if (available > 0) params.width = Math.min(available, params.width);
        return new Holder(card);
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        Clip clip = clips.get(position);
        boolean clinic = clip.segment() == Segment.CLINIC;
        View card = holder.itemView;
        var context = card.getContext();
        var params = (RecyclerView.LayoutParams) card.getLayoutParams();
        params.setMarginEnd(position == clips.size() - 1 ? 0 :
                Math.round(10 * context.getResources().getDisplayMetrics().density));
        TextView title = card.findViewById(R.id.guideVideoSegment);
        TextView path = card.findViewById(R.id.guideVideoPath);
        TextView hint = card.findViewById(R.id.guideVideoHint);
        title.setText(clinic ? R.string.guide_video_segment_clinic : R.string.guide_video_segment_entrance);
        path.setText(clinic ? R.string.guide_video_path_clinic : R.string.guide_video_path_entrance);
        hint.setText(clinic ? R.string.guide_video_clinic_hint : R.string.guide_video_entrance_hint);
        hint.setCompoundDrawablesRelativeWithIntrinsicBounds(clinic ? 0 : R.drawable.ic_guide_video_walk, 0, 0, 0);
        card.setContentDescription(context.getString(R.string.guide_video_card_description,
                title.getText(), path.getText(), hint.getText()));
        card.setOnClickListener(v -> onPlay.accept(clip));
        holder.clip = clip;
        holder.poster.setImageDrawable(null);
        worker.execute(() -> {
            Bitmap frame = HospitalRouteVideoSource.poster(clip);
            if (frame != null) card.post(() -> {
                if (holder.clip == clip) holder.poster.setImageBitmap(frame);
            });
        });
    }

    @Override public void onViewRecycled(@NonNull Holder holder) {
        holder.clip = null;
        holder.poster.setImageDrawable(null);
        holder.itemView.setOnClickListener(null);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView poster;
        Clip clip;

        Holder(View card) {
            super(card);
            poster = card.findViewById(R.id.guideVideoPoster);
        }
    }
}
