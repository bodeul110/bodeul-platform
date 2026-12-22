package com.example.bodeul.data;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingMeetingLocationSelection;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import org.junit.After;
import org.junit.Test;

public class BookingVisitDraftTest {
    private final User patient = new User("one", UserRole.PATIENT, "환자", "", "");
    private final BookingVisitDraft visit = new BookingVisitDraft("one",
            new BookingHospitalSelection("예시 병원", "내과"),
            new BookingMeetingLocationSelection("", ""), "", "");

    @After public void reset() { BookingVisitDraft.clear(); }

    @Test public void changingAccountDiscardsEvenWhenNameAndRoleMatch() {
        BookingVisitDraft.save(patient, visit);
        assertSame(visit, BookingVisitDraft.forUser(new User("one", UserRole.PATIENT, "변경", "", "")));
        BookingVisitDraft.checkAccount(new User("two", UserRole.PATIENT, "환자", "", ""));
        assertNull(BookingVisitDraft.forUser(patient));
    }

    @Test public void mismatchedOwnerAndNonPatientCannotSave() {
        BookingVisitDraft.save(new User("two", UserRole.PATIENT, "", "", ""), visit);
        BookingVisitDraft.save(new User("one", UserRole.GUARDIAN, "", "", ""), visit);
        assertNull(BookingVisitDraft.forUser(patient));
    }

    @Test public void signOutAndResetDiscardPermanently() {
        BookingVisitDraft.save(patient, visit);
        assertNull(BookingVisitDraft.forUser(null));
        assertNull(BookingVisitDraft.forUser(patient));
        BookingVisitDraft.save(patient, visit);
        BookingVisitDraft.clear();
        assertNull(BookingVisitDraft.forUser(patient));
    }
}
