package com.example.bodeul.ui.common;

import android.content.Context;
import com.example.bodeul.R;

public final class SessionRecordText {
    private SessionRecordText() {}

    public static String receivedTime(long time) {
        var format = new java.text.SimpleDateFormat("M월 d일 a h:mm", java.util.Locale.KOREA);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Seoul"));
        return format.format(new java.util.Date(time));
    }

    public static String condition(Context context, String code) {
        return switch (code) {
            case "GOOD" -> context.getString(R.string.final_check_good);
            case "NORMAL" -> context.getString(R.string.final_check_normal);
            case "TIRED" -> context.getString(R.string.final_check_tired);
            default -> "";
        };
    }
}
