package com.example.bodeul.ui.manager;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 바코드 원문 대신 대기번호와 분 단위 시간만 남긴다. 알 수 없는 환자번호·URL은 추측하지 않는다. */
record ReceptionTicket(String queue, String minutes) {
    private static final Pattern TICKET = Pattern.compile(
            "(?:(?:대기\\s*번호|접수\\s*번호|queue)\\s*[:=]?\\s*)?([A-Za-z]?-?[0-9]{1,5})"
            + "(?:[ ,;|\\r\\n]+(?:(?:예상\\s*)?대기\\s*시간|wait)\\s*[:=]?\\s*([0-9]{1,3})\\s*분?)?",
            Pattern.CASE_INSENSITIVE);

    // 촬영본은 바코드와 달리 환자번호·날짜·대기 인원이 섞여 있으므로 표제를 반드시 확인한다.
    private static final Pattern QUEUE = Pattern.compile(
            "^(?:(?:대기|접수|수납)번호|수납|순번|번호표|QUEUE)[:：=]?([A-Za-z]?[0-9]{1,5}|[A-Za-z]-[0-9]{1,5})번?$");
    private static final Pattern TIME = Pattern.compile("^(?:예상)?대기시간[:：=]?([0-9]{1,3})분$");

    static ReceptionTicket fromPrint(String raw) {
        if (raw == null || raw.length() > 8192) return null;
        String queue = null;
        String wait = "";
        String previous = "";
        for (String row : raw.split("[\\r\\n]+")) {
            String line = row.replaceAll("\\s+", "");
            if (line.length() > 40 || line.isEmpty()) { previous = ""; continue; }
            Matcher number = QUEUE.matcher(line);
            if (!number.matches()) number = QUEUE.matcher(previous + line);
            if (number.matches()) {
                if (queue != null && !queue.equals(number.group(1))) return null;
                queue = number.group(1);
            }
            Matcher minutes = TIME.matcher(line);
            if (!minutes.matches()) minutes = TIME.matcher(previous + line);
            if (minutes.matches()) {
                if (!wait.isEmpty() && !wait.equals(minutes.group(1))) return null;
                wait = minutes.group(1);
            }
            previous = line.matches("(?:(?:대기|접수|수납)번호|수납|순번|번호표|QUEUE|(?:예상)?대기시간)[:：=]?")
                    ? line : "";
        }
        if (queue == null) return null;
        return new ReceptionTicket(queue, ManagerGuideReceptionInputPolicy.parseWaitMinutes(wait) == 0 ? "" : wait);
    }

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
