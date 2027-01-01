package com.example.bodeul.ui.manager;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 바코드 원문 대신 대기번호와 분 단위 시간만 남긴다. 알 수 없는 환자번호·URL은 추측하지 않는다. */
record ReceptionTicket(String queue, String minutes) {
    private static final Pattern TICKET = Pattern.compile(
            "(?:(?:대기\\s*번호|접수\\s*번호|queue)\\s*[:=]?\\s*)?([A-Za-z]?-?[0-9]{1,5})"
            + "(?:[ ,;|\\r\\n]+(?:(?:예상\\s*)?대기\\s*시간|wait)\\s*[:=]?\\s*([0-9]{1,3})\\s*분?)?",
            Pattern.CASE_INSENSITIVE);

    static ReceptionTicket parse(String raw) {
        if (raw == null || raw.length() > 96) return null;
        Matcher match = TICKET.matcher(raw.trim());
        if (!match.matches() || match.group(1).startsWith("-")) return null;
        String time = match.group(2);
        if (time == null) return new ReceptionTicket(match.group(1), "");
        int minutes = ManagerGuideReceptionInputPolicy.parseWaitMinutes(time);
        return minutes == 0 ? null : new ReceptionTicket(match.group(1), Integer.toString(minutes));
    }

    @Override public String toString() { return "ReceptionTicket[비공개]"; }
}
