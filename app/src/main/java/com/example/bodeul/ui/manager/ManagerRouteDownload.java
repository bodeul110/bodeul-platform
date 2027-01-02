package com.example.bodeul.ui.manager;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;
import com.example.bodeul.data.guide.RouteVideoDelivery;

import java.util.function.BiConsumer;

/** 요청 세대가 바뀐 뒤 도착한 목록과 조각은 살아 있는 화면으로 돌려보내지 않는다. */
final class ManagerRouteDownload {
    private final RouteVideoDelivery service;
    private final RecyclerView list;
    private final TextView status;
    private final View retry;
    private final BiConsumer<Clip, Boolean> play;
    private final java.util.function.Consumer<String> ready;
    private RouteVideoDelivery.Request request;
    private RouteVideoDelivery.Album album;
    private Segment selection;
    private boolean visible;
    private boolean busy;
    private volatile long generation;

    ManagerRouteDownload(Activity host, RouteVideoDelivery service,
            java.util.function.Consumer<String> ready, BiConsumer<Clip, Boolean> play) {
        this.service = service;
        this.ready = ready;
        this.play = play;
        list = host.findViewById(R.id.guideVideoList);
        status = host.findViewById(R.id.guideVideoNetworkStatus);
        retry = host.findViewById(R.id.guideVideoNetworkRetry);
        retry.setOnClickListener(v -> lookup());
    }

    boolean bound() { return request != null; }

    void bind(RouteVideoDelivery.Request value) {
        if (value.equals(request)) return;
        clear();
        request = value;
        list.setAdapter(null);
        list.setVisibility(View.GONE);
    }

    void visible(boolean value) {
        if (!bound() || visible == value) return;
        visible = value;
        if (value) lookup();
        else reset();
    }

    void clear() {
        if (bound()) reset();
        request = null;
        visible = false;
    }

    private void reset() {
        generation++;
        busy = false;
        album = null;
        selection = null;
        list.setAdapter(null);
        list.setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
    }

    private void lookup() {
        if (!visible || !bound() || busy) return;
        long ticket = ++generation;
        busy = true;
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.guide_video_network_loading);
        retry.setVisibility(View.GONE);
        service.lookup(request, new RepositoryCallback<>() {
            @Override public void onSuccess(RouteVideoDelivery.Album result) {
                if (ticket != generation) return;
                busy = false;
                album = result;
                status.setVisibility(View.GONE);
                list.setAdapter(new ManagerGuideVideoAdapter(segment -> load(segment, true)));
                list.setVisibility(View.VISIBLE);
                Segment retrySegment = selection;
                selection = null;
                ready.accept(result.fingerprint());
                if (retrySegment != null && !busy) load(retrySegment, true);
            }
            @Override public void onError(String ignored) { fail(ticket); }
        });
    }

    void load(Segment segment, boolean start) {
        if (!visible || !bound() || busy || album == null) return;
        long ticket = ++generation;
        busy = true;
        selection = segment;
        status.setText(R.string.guide_video_network_loading);
        status.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        album.request(segment, () -> generation == ticket, progress -> {
            if (generation != ticket || !busy) return;
            status.setText(status.getContext().getString(R.string.guide_video_network_progress, progress));
        }, new RepositoryCallback<>() {
            @Override public void onSuccess(Clip clip) {
                if (generation != ticket) return;
                if (clip == null || clip.segment() != selection || !clip.available()) {
                    fail(ticket);
                    return;
                }
                selection = null;
                status.setVisibility(View.GONE);
                busy = false;
                play.accept(clip, start);
            }
            @Override public void onError(String ignored) { fail(ticket); }
        });
    }

    private void fail(long ticket) {
        if (ticket != generation) return;
        generation++;
        busy = false;
        album = null;
        status.setVisibility(View.VISIBLE);
        status.setText(R.string.guide_video_network_error);
        list.setAdapter(null);
        list.setVisibility(View.GONE);
        retry.setVisibility(View.VISIBLE);
    }
}
