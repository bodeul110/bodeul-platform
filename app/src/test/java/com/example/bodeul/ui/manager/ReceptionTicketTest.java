package com.example.bodeul.ui.manager;

import static org.junit.Assert.*;

import org.junit.Test;

public class ReceptionTicketTest {
    @Test public void onlyExplicitTimesAreAcceptedAndLeadingZeroesSurvive() {
        assertEquals(new ReceptionTicket("0511", ""), ReceptionTicket.parse("0511"));
        assertEquals(new ReceptionTicket("A-12", "35"), ReceptionTicket.parse("대기번호 A-12\n예상 대기 시간 035분"));
        assertEquals(new ReceptionTicket("128", "999"), ReceptionTicket.parse("queue=128;wait=999"));
        assertFalse(ReceptionTicket.parse("0192").toString().contains("0192"));
    }

    @Test public void identifiersUrlsAndAmbiguousWaitDataAreNotTickets() {
        for (String value : new String[]{null, "", "-12", "1234567890", "123 4", "대기번호 123 대기인수 7명",
                "환자번호 123", "https://example.invalid/123", "123 wait=0", "123 wait=1000", "123\n456"}) {
            assertNull(ReceptionTicket.parse(value));
        }
    }
}
