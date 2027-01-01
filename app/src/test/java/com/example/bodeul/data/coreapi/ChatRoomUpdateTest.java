package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.ChatRoomUpdate;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class ChatRoomUpdateTest {
    private static JSONObject room(Object id, Object time, Object unread) throws JSONException {
        return new JSONObject().put("appointmentId", id).put("lastMessageAtMillis", time).put("unread", unread);
    }

    private static Map<String, ChatRoomUpdate> parse(JSONArray rooms) throws JSONException {
        return CoreApiCompanionSessionClient.parseChatActivity(new JSONObject().put("rooms", rooms));
    }

    @Test public void distinguishesEmptyFromReadAndUnreadWithoutMessageText() throws Exception {
        assertTrue(parse(new JSONArray()).isEmpty());
        var items = parse(new JSONArray().put(room("a", 0, false)).put(room("b", 1800000000000L, true)));
        assertEquals(new ChatRoomUpdate(0, false), items.get("a"));
        assertEquals(new ChatRoomUpdate(1800000000000L, true), items.get("b"));
    }

    @Test public void malformedOrDuplicateMetadataIsNotAnEmptyList() throws Exception {
        assertThrows(JSONException.class, () -> CoreApiCompanionSessionClient.parseChatActivity(new JSONObject()));
        for (var invalid : new JSONObject[]{room(1, 5, false), room(" ", 1, true), room("x", 0, true),
                room("x", -1, false), room("x", "1", true), room("x", 1.1, true), room("x", 1, "true"),
                room("a", 3, true)}) {
            assertThrows(JSONException.class, () -> parse(new JSONArray().put(room("a", 0, false)).put(invalid)));
        }
        JSONArray large = new JSONArray();
        for (int i = 0; i < 101; i++) large.put(room("x" + i, 1, false));
        assertThrows(JSONException.class, () -> parse(large));
    }

    @Test public void boundedPreviewsDoNotLeakIntoLogsOrBreakOlderServers() throws Exception {
        JSONObject row = room("a", 5000, true).put("unreadCount", 100).put("preview", "합성 예시");
        ChatRoomUpdate item = parse(new JSONArray().put(row)).get("a");
        assertEquals(100, item.unreadCount());
        assertEquals("합성 예시", item.preview());
        assertFalse(item.toString().contains(item.preview()));
        for (var invalid : new JSONObject[]{room("a", 0, false).put("unreadCount", 0).put("preview", "x"),
                room("a", 1, false).put("unreadCount", 1), room("a", 1, true).put("unreadCount", 101),
                room("a", 1, true).put("unreadCount", "1"), room("a", 1, true).put("unreadCount", 0),
                room("a", 1, true).put("unreadCount", 1).put("preview", "가".repeat(65))}) {
            assertThrows(JSONException.class, () -> parse(new JSONArray().put(invalid)));
        }
    }
}
