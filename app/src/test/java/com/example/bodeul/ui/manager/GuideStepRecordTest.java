package com.example.bodeul.ui.manager;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class GuideStepRecordTest {
    @Test public void answersNeverImportPrivateLinesOrReplaceEditedAnswers() {
        String result = ConsultationAnswerNote.importAnswers("[1] 수정한 답변",
                "개인 메모\n[1] 이전 답변\n[2] 두 번째\n[3] 중복\n[3] 다른 답변\n추가 원문",
                Arrays.asList("[1]", "[2]", "[3]"));
        assertEquals("[1] 수정한 답변\n[2] 두 번째", result);
    }

    @Test public void visitPreferenceOnlyUsesTheLastTaggedLine() {
        assertEquals("검증약국", ManagerPharmacyChoice.preference("요청\n방문 약국: 검증약국", "방문 약국:"));
        assertEquals("", ManagerPharmacyChoice.preference("방문 약국: 이전\n다른 요청", "방문 약국:"));
        assertEquals("", ManagerPharmacyChoice.preference("방문 약국:", "방문 약국:"));
    }
}
