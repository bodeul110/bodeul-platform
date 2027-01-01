package com.example.bodeul.ui.manager;

import java.util.ArrayList;
import java.util.Arrays;

/** 질문 원문은 보관하지 않고, 진료 메모의 번호가 붙은 한 줄만 편집한다. */
final class ConsultationAnswerNote {
    static final int LIMIT = 2000;
    private final String prefix;
    private final String[] lines;
    private int index = -1;

    ConsultationAnswerNote(String note, String label) {
        prefix = label + " ";
        lines = note.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].startsWith(prefix)) continue;
            if (index != -1) {
                index = -2;
                return;
            }
            index = i;
        }
    }

    static String importAnswers(String current, String source, java.util.List<String> labels) {
        String result = current;
        for (String label : labels) {
            String answer = new ConsultationAnswerNote(source, label).answer().trim();
            ConsultationAnswerNote destination = new ConsultationAnswerNote(result, label);
            if (!answer.isEmpty() && !destination.ambiguous() && destination.answer().isEmpty()) {
                result = destination.withAnswer(answer);
            }
        }
        return result;
    }

    boolean ambiguous() { return index == -2; }

    String answer() { return index < 0 ? "" : lines[index].substring(prefix.length()); }

    String withAnswer(String text) {
        if (ambiguous()) return null;
        var updated = new ArrayList<>(Arrays.asList(lines));
        String clean = text.replace('\r', ' ').replace('\n', ' ').trim();
        if (clean.isEmpty()) {
            if (index >= 0) updated.remove(index);
        } else if (index >= 0) {
            updated.set(index, prefix + clean);
        } else {
            if (lines.length == 1 && lines[0].isEmpty()) updated.clear();
            updated.add(prefix + clean);
        }
        return String.join("\n", updated);
    }
}
