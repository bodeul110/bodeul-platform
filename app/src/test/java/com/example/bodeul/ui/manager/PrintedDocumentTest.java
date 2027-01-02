package com.example.bodeul.ui.manager;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class PrintedDocumentTest {
    @Test public void paymentSlipKeepsLeadingZeroAndNeverTurnsPeopleIntoMinutes() {
        var ticket = ReceptionTicket.fromPrint("수 납\n0511\n대기인수 : 007 명\n2024년 11월 14일\n오전 10시 27분");
        assertEquals("0511", ticket.queue());
        assertEquals("", ticket.minutes());
        assertFalse(ticket.toString().contains("0511"));
    }

    @Test public void ticketNumberAndMinutesNeedLabelsAndUnambiguousValues() {
        var ticket = ReceptionTicket.fromPrint("접수 번호 : A-34번\r\n예상 대기 시간\n15분");
        assertEquals("A-34", ticket.queue());
        assertEquals("15", ticket.minutes());
        assertEquals("", ReceptionTicket.fromPrint("대기번호 008\n대기시간: 0분").minutes());
        for (String raw : new String[]{"0301", "환자번호: 12345", "순번 123456", "수납\n2027년", "수납\n-11",
                "대기번호 A1\n접수번호 A2", "수납: 031\n대기 시간: 30분\n대기시간 31분", "011-1234-1234"}) {
            assertNull(ReceptionTicket.fromPrint(raw));
        }
    }

    @Test public void textRecognitionNeverAssumesChangesOrExtractsUnlabelledNumbers() {
        assertEquals(List.of("가상성분정 1.5mg", "연습물약 20mL"), PrescriptionLines.extract(
                "환자: 합성자료\n1. 가상성분정 1.5 mg\n연습물약20mL\n가상성분정1.5mg\n"
                        + "주민번호 000000\n복용량 50mg\n투여량 5mg\n가상성분정 0mg\n임의 4\n주의 1일 2회\n이름 3mg\n5mg"));
        assertTrue(PrescriptionLines.extract(null).isEmpty());
        assertTrue(PrescriptionLines.extract("환자ID: 3mg\n2일분\n가상약 500mg 추가").isEmpty());
    }

    @Test public void reviewPreservesManualNotesAndDoesNotRepeatConfirmedLines() {
        assertEquals("", PrescriptionLines.confirmed("합성정 5mg"));
        assertEquals("테스트정 10mg", PrescriptionLines.confirmed("[처방 확인] 테스트정 10mg"));
        assertEquals("약국에 확인\n합성정 5mg\n[처방 확인] 테스트정 10mg",
                PrescriptionLines.append("약국에 확인\n합성정 5mg", "합성정 5mg\n테스트정 10mg\n테스트정 10mg"));
        assertEquals("기존 내용", PrescriptionLines.append("기존 내용", " "));
    }
}
