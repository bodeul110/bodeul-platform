package com.example.bodeul.data.guide;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** 계정·동행·두 구간 버전이 일치하는 동안만 재생할 수 있는 길안내 목록이다. */
public interface RouteVideoDelivery {
    record Request(String session, String id, String version) {}

    interface Album {
        String fingerprint();
        void request(Segment segment, BooleanSupplier active, IntConsumer progress, RepositoryCallback<Clip> callback);
    }

    void lookup(Request request, RepositoryCallback<Album> callback);
}
