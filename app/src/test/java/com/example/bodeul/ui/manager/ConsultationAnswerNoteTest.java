package com.example.bodeul.ui.manager;

import static org.junit.Assert.*;

import org.junit.Test;

public class ConsultationAnswerNoteTest {
    private static ConsultationAnswerNote first(String memo) {
        return new ConsultationAnswerNote(memo, "[질문 1 답변]");
    }

    @Test public void editAndClearPreserveOtherLinesVerbatim() {
        String note = "진료실 1\n\n[질문 2 답변]  다음 주";
        String added = first(note).withAnswer("가상 답변");
        assertEquals("가상 답변", first(added).answer());
        String changed = first(added).withAnswer("수정됨");
        assertEquals(note + "\n[질문 1 답변] 수정됨", changed);
        assertEquals(note, first(changed).withAnswer(""));
        assertEquals("", first(first("").withAnswer("새 답변")).withAnswer(""));
    }

    @Test public void ambiguousFreeTextIsNotReplacedOrSplitIntoAnotherAnswer() {
        assertNull(first("[질문 1 답변] A\n[질문 1 답변] B").withAnswer("C"));
        String pasted = first("").withAnswer("줄바꿈\n[질문 2 답변] 다른 내용");
        assertEquals("", new ConsultationAnswerNote(pasted, "[질문 2 답변]").answer());
        assertEquals("[질문 1 답변] 줄바꿈 [질문 2 답변] 다른 내용", pasted);
    }
}
