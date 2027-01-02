package com.example.bodeul.data.coreapi;

import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;
import com.example.bodeul.data.guide.RouteVideoDelivery.Request;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.example.bodeul.data.coreapi.RouteVideoCache.CHUNK;
import static org.junit.Assert.*;

public class RouteVideoCacheTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final byte[] movie = new byte[2 * CHUNK + 91];
    private final List<Integer> requests = new ArrayList<>();
    private final Request route = new Request("90000000-0000-0000-0000-000000000123", "step", "latest");

    private RouteVideoCache.Item item() throws Exception {
        movie[32] = 1;
        movie[CHUNK + 2] = 3;
        movie[movie.length - 1] = 4;
        StringBuilder sha = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(movie)) sha.append(String.format("%02x", b));
        return new RouteVideoCache.Item(Segment.CLINIC, movie.length, sha.toString());
    }

    private byte[] slice(int index) {
        requests.add(index);
        return Arrays.copyOfRange(movie, index, Math.min(movie.length, index + CHUNK));
    }

    @Test public void restartsAtLastWholePartAndStillRechecksCache() throws Exception {
        var cache = new RouteVideoCache(temp.getRoot());
        var asset = item();
        assertThrows(IOException.class, () -> cache.load("t1", asset, () -> true, offset -> {
            if (offset == CHUNK) throw new IOException();
            return slice(offset);
        }, p -> {}));
        assertEquals(List.of(0), requests);
        requests.clear();
        List<Integer> progress = new ArrayList<>();
        var clip = cache.load("t1", asset, () -> true, this::slice, progress::add);
        assertEquals(List.of(CHUNK, CHUNK * 2), requests);
        assertEquals(Integer.valueOf(100), progress.get(progress.size() - 1));
        assertArrayEquals(movie, Files.readAllBytes(clip.file().toPath()));
        assertThrows(IOException.class, () -> cache.load("t1", asset, () -> true,
                ignored -> { throw new IOException(); }, ignored -> {}));
        requests.clear();
        assertEquals(clip, cache.load("t1", asset, () -> true, this::slice, p -> {}));
        assertEquals(List.of(0), requests);
    }

    @Test public void replacementAndSameSizeDamageCannotShowStaleContent() throws Exception {
        var cache = new RouteVideoCache(temp.getRoot());
        var asset = item();
        var old = cache.load("v1", asset, () -> true, this::slice, p -> {});
        Files.write(old.file().toPath(), new byte[movie.length]);
        requests.clear();
        var repaired = cache.load("v1", asset, () -> true, this::slice, p -> {});
        assertEquals(3, requests.size());
        assertArrayEquals(movie, Files.readAllBytes(repaired.file().toPath()));
        assertThrows(IOException.class, () -> cache.load("v2", asset, () -> true,
                offset -> new byte[slice(offset).length], p -> {}));
        assertFalse(old.file().exists());
        requests.clear();
        var replaced = cache.load("v2", asset, () -> true, this::slice, p -> {});
        assertNotEquals(old.file(), replaced.file());
        assertEquals(List.of(0, CHUNK, 2 * CHUNK), requests);
    }

    @Test public void neverCommitsAfterRevocationOrPartialResponse() throws Exception {
        var cache = new RouteVideoCache(temp.getRoot());
        var asset = item();
        AtomicBoolean active = new AtomicBoolean(true);
        assertThrows(InterruptedIOException.class, () -> cache.load("user", asset, active::get,
                offset -> { active.set(false); return slice(offset); }, p -> fail()));
        assertThrows(IOException.class, () -> cache.load("user", asset, () -> true,
                offset -> new byte[40], p -> fail()));
        requests.clear();
        cache.load("new-user", asset, () -> true, this::slice, p -> {});
        assertEquals(List.of(0, CHUNK, 2 * CHUNK), requests);
    }

    @Test public void validatesLocalScopeAndRequiresExactlyBothKnownSegments() throws Exception {
        assertFalse(CoreApiRouteVideo.valid(new Request("../s", "ok", "v1")));
        assertFalse(CoreApiRouteVideo.valid(new Request(route.session(), "url/path", "v1")));
        assertFalse(CoreApiRouteVideo.valid(new Request(route.session(), "ok", "../s")));
        String json = "{\"assetId\":\"step\",\"version\":\"latest\",\"segments\":["
                + "{\"segment\":\"CLINIC\",\"size\":3,\"sha256\":\"" + "a".repeat(64) + "\"},"
                + "{\"segment\":\"ENTRANCE\",\"size\":1,\"sha256\":\"" + "b".repeat(64) + "\"}]}";
        assertEquals(2, CoreApiRouteVideo.items(route, new JSONObject(json)).size());
        for (String bad : List.of(json.replace("latest", "old"), json.replace("CLINIC", "ENTRANCE"),
                json.replace(":3,", ":4294967297,"), json.replace(":3,", ":0,"),
                json.replace(":3,", ":250000000,"), json.replace("b".repeat(64), "a".repeat(64)))) {
            assertThrows(Exception.class, () -> CoreApiRouteVideo.items(route, new JSONObject(bad)));
        }
    }
}
