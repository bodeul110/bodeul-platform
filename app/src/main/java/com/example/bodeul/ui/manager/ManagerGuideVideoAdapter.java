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
    private final List<Segment> segments;
    private final List<Clip> clips;
    private final Executor worker;
    private final Consumer<Segment> onPlay;

    ManagerGuideVideoAdapter(List<Clip> clips, Executor worker, Consumer<Clip> onPlay) {
        this.clips = clips;
        this.worker = worker;
        segments = new java.util.ArrayList<>();
        for (Clip clip : clips) segments.add(clip.segment());
        this.onPlay = segment -> onPlay.accept(clips.get(segments.indexOf(segment)));
    }

    ManagerGuideVideoAdapter(Consumer<Segment> onPlay) {
        segments = java.util.Arrays.asList(Segment.values());
        clips = java.util.Collections.emptyList();
        worker = null;
        this.onPlay = onPlay;
    }

    @Override public int getItemCount() { return segments.size(); }

    @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        View card = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_guide_video, parent, false);
        var params = (RecyclerView.LayoutParams) card.getLayoutParams();
        RecyclerView recycler = (RecyclerView) parent;
        int width = recycler.getLayoutManager().getWidth();
        int peek = segments.size() > 1 ? Math.round(42 * parent.getResources().getDisplayMetrics().density)
                : parent.getPaddingEnd();
        int available = width - parent.getPaddingStart() - peek;
        if (available > 0) params.width = Math.min(available, params.width);
        return new Holder(card);
    }

    @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
        Segment segment = segments.get(position);
        Labels labels = switch (segment) {
            case CLINIC -> new Labels(R.string.guide_video_segment_clinic, R.string.guide_video_path_clinic,
                    R.string.guide_video_clinic_hint, 0);
            case ENTRANCE -> new Labels(R.string.guide_video_segment_entrance, R.string.guide_video_path_entrance,
                    R.string.guide_video_entrance_hint, R.drawable.ic_guide_video_walk);
        };
        View card = holder.itemView;
        var context = card.getContext();
        var params = (RecyclerView.LayoutParams) card.getLayoutParams();
        params.setMarginEnd(position == segments.size() - 1 ? 0 :
                Math.round(10 * context.getResources().getDisplayMetrics().density));
        TextView title = card.findViewById(R.id.guideVideoSegment);
        TextView path = card.findViewById(R.id.guideVideoPath);
        TextView hint = card.findViewById(R.id.guideVideoHint);
        title.setText(labels.title());
        path.setText(labels.path());
        hint.setText(labels.hint());
        hint.setCompoundDrawablesRelativeWithIntrinsicBounds(labels.icon(), 0, 0, 0);
        card.setContentDescription(context.getString(R.string.guide_video_card_description,
                title.getText(), path.getText(), hint.getText()));
        card.setOnClickListener(v -> onPlay.accept(segment));
        if (clips.isEmpty()) {
            holder.clip = null;
            holder.poster.setImageResource(R.drawable.bodeul_final_history_hospital);
            return;
        }
        Clip clip = clips.get(position);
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

    private record Labels(int title, int path, int hint, int icon) {}

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView poster;
        Clip clip;

        Holder(View card) {
            super(card);
            poster = card.findViewById(R.id.guideVideoPoster);
        }
    }
}
