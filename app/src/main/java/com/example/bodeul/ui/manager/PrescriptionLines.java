package com.example.bodeul.ui.manager;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/** 용량 표시가 한 행에 있는 인쇄 항목만 제안한다. 시간표·약품코드·진단·개인정보는 제안하지 않는다. */
final class PrescriptionLines {
    private PrescriptionLines() {}
    // 과거 자유 메모는 명시적인 처방 확인 기록으로 해석하지 않는다.
    private static final String CONFIRMED = "[처방 확인] ";

    static String confirmed(String line) {
        return line != null && line.startsWith(CONFIRMED) ? line.substring(CONFIRMED.length()).trim() : "";
    }
    private static final Pattern ENTRY = Pattern.compile(
            "^(?:[0-9]{1,2}[.)]\\s*)?([가-힣a-zA-Z]{2,30})\\s*"
            + "([0-9]{1,4}(?:\\.[0-9]{1,3})?)\\s*(mg|g|ml|mcg|μg|밀리그램|마이크로그램|밀리리터)$",
            Pattern.CASE_INSENSITIVE);

    static List<String> extract(String raw) {
        if (raw == null || raw.length() > 16384) return java.util.Collections.emptyList();
        LinkedHashSet<String> items = new LinkedHashSet<>();
        for (String row : raw.split("[\\r\\n]+")) {
            if (row.length() > 80) continue;
            var match = ENTRY.matcher(row.trim());
            if (!match.matches() || match.group(2).matches("0+(\\.0+)?")) continue;
            var name = match.group(1);
            if (name.matches(".*(?:합계|총량|용량|투약|투여|복용|환자|성명|주소|보험|진료|전화|처방|체중|이름|코드|금액|병원|약국).*")) continue;
            items.add(name + " " + match.group(2) + match.group(3));
            if (items.size() > 20) return java.util.Collections.emptyList();
        }
        return new ArrayList<>(items);
    }

    static String append(String note, String reviewed) {
        LinkedHashSet<String> lines = new LinkedHashSet<>();
        for (String row : note.split("[\\r\\n]+")) {
            lines.add(row.trim());
            lines.add(confirmed(row.trim()));
        }
        StringBuilder result = new StringBuilder(note.trim());
        for (String candidate : reviewed.split("[\\r\\n]+")) {
            String value = candidate.trim();
            if (value.isEmpty() || !lines.add(value)) continue;
            if (result.length() > 0) result.append('\n');
            result.append(CONFIRMED).append(value);
        }
        return result.toString();
    }
}
