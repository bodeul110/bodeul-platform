package com.example.bodeul.data.coreapi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;
import com.example.bodeul.data.guide.RouteVideoDelivery;
import com.google.firebase.auth.FirebaseAuth;

import org.json.JSONObject;

import java.io.IOException;
import java.util.EnumMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** 별도 큐로 내려받아 큰 영상이 예약 조회·단계 저장을 지연시키지 않게 한다. */
public final class CoreApiRouteVideo implements RouteVideoDelivery {
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();
    private static final String ERROR = "영상을 불러오지 못했습니다. 지도나 글로 길을 확인해 주세요.";
    private final CoreApiAuthenticatedClient client;
    private final RouteVideoCache cache;
    private final Handler main = new Handler(Looper.getMainLooper());

    public CoreApiRouteVideo(Context context) {
        client = new CoreApiAuthenticatedClient(context, QUEUE, 4096);
        cache = new RouteVideoCache(context.getCacheDir());
    }

    @Override public void lookup(Request request, RepositoryCallback<Album> callback) {
        var account = FirebaseAuth.getInstance().getCurrentUser();
        if (!BuildConfig.INTEGRATED_PREVIEW || account == null || !valid(request)) {
            client.postError(callback, ERROR);
            return;
        }
        String uid = account.getUid();
        String path = "/api/companion-sessions/" + request.session() + "/route-video";
        client.executeForAccount(uid, (token, proof) -> {
            JSONObject data = client.requestJson("GET", path, null, token, proof);
            var items = items(request, data);
            String mark = items.get(Segment.CLINIC).hash() + items.get(Segment.ENTRANCE).hash();
            return new Album() {
                @Override public String fingerprint() { return mark; }

                @Override public void request(Segment segment, BooleanSupplier active, IntConsumer progress,
                        RepositoryCallback<Clip> receiver) {
                    String scope = uid + ":" + request.session() + ":" + request.id() + ":" + request.version();
                    RouteVideoCache.Item item = items.get(segment);
                    client.executeForAccount(uid, (idToken, appCheck) -> cache.load(scope, item,
                            () -> active.getAsBoolean() && CoreApiAuthenticatedClient.matchesAccount(uid),
                            offset -> client.requestRoutePart(path + "/" + segment.name() + "?offset=" + offset,
                                    item.hash(), idToken, appCheck),
                            percent -> main.post(() -> { if (active.getAsBoolean()) progress.accept(percent); })),
                            receiver, ERROR, "길안내 구간");
                }
            };
        }, callback, ERROR, "길안내 목록");
    }

    static boolean valid(Request request) {
        try {
            return request != null && request.session() != null
                    && UUID.fromString(request.session()).toString().equalsIgnoreCase(request.session())
                    && request.id() != null && request.id().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}")
                    && request.version() != null && request.version().matches("[A-Za-z0-9][A-Za-z0-9_-]{0,79}");
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static EnumMap<Segment, RouteVideoCache.Item> items(Request request, JSONObject data) throws Exception {
        if (!valid(request) || !request.id().equals(data.opt("assetId")) || !request.version().equals(data.opt("version"))) {
            throw new IOException(ERROR);
        }
        var assets = data.getJSONArray("segments");
        if (assets.length() != Segment.values().length) throw new IOException(ERROR);
        var results = new EnumMap<Segment, RouteVideoCache.Item>(Segment.class);
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            Segment segment = Segment.valueOf(asset.getString("segment"));
            if (!(asset.get("size") instanceof Integer size) || results.containsKey(segment)) throw new IOException(ERROR);
            results.put(segment, new RouteVideoCache.Item(segment, size, asset.getString("sha256")));
        }
        if (results.get(Segment.CLINIC).hash().equals(results.get(Segment.ENTRANCE).hash())) throw new IOException(ERROR);
        return results;
    }
}
