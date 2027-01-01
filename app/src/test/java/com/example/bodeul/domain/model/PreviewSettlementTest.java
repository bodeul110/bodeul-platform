package com.example.bodeul.domain.model;

import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class PreviewSettlementTest {
    private static AppointmentRequest booking(String id, String owner, AppointmentStatus status,
                                              String method, String payment, int amount) {
        return new AppointmentRequest(id, "p", "", "", "", "2027-01-02 12:00", "", "",
                status, owner, "", "", "", "", "", "", "", "", "", "", "", method, "NONE",
                amount, 0, 0, amount, payment, "", "", "");
    }

    private static AppointmentRequest card(String id) {
        return booking(id, "manager", AppointmentStatus.COMPLETED, "CARD", "PREVIEW_CARD_SIMULATED", 40_000);
    }

    @Test public void countsOnlyCompletedSimulatedCardAndDeposit() {
        PreviewSettlement summary = PreviewSettlement.from(Arrays.asList(
                card("a"),
                booking("b", "manager", AppointmentStatus.COMPLETED, "BANK_TRANSFER", "PREVIEW_DEPOSIT_SIMULATED", 35_000),
                booking("c", "manager", AppointmentStatus.CANCELED, "CARD", "PREVIEW_CARD_SIMULATED", 40_000),
                booking("d", "manager", AppointmentStatus.COMPLETED, "BANK_TRANSFER", "DEPOSIT_CONFIRMED", 40_000),
                booking("e", "manager", AppointmentStatus.COMPLETED, "CARD", "REFUNDED", 40_000),
                booking("f", "manager", AppointmentStatus.MATCHED, "CARD", "PREVIEW_CARD_SIMULATED", 40_000),
                booking("g", "manager", AppointmentStatus.COMPLETED, "BANK_TRANSFER", "PREVIEW_DEPOSIT_DUE", 40_000)));
        assertEquals(2, summary.incomes().size());
        assertEquals(75_000, summary.available(Wallet.empty()));
    }

    @Test public void rejectsUnexpectedOwnerDuplicateAndInvalidPayment() {
        assertThrows(IllegalArgumentException.class, () -> PreviewSettlement.from(Arrays.asList(card("a"), card("a"))));
        assertThrows(IllegalArgumentException.class, () -> PreviewSettlement.from(Arrays.asList(card("a"),
                booking("b", "other", AppointmentStatus.COMPLETED, "CARD", "PREVIEW_CARD_SIMULATED", 40_000))));
        assertThrows(IllegalArgumentException.class, () -> PreviewSettlement.from(Collections.singletonList(
                booking("a", "manager", AppointmentStatus.COMPLETED, "BANK_TRANSFER", "PREVIEW_CARD_SIMULATED", 40_000))));
        assertThrows(IllegalArgumentException.class, () -> PreviewSettlement.from(Collections.singletonList(
                booking("a", "manager", AppointmentStatus.COMPLETED, "CARD", "PREVIEW_CARD_SIMULATED", -1))));
    }

    @Test public void bankIsRequiredAndSwitchingBankPreservesDebits() {
        PreviewSettlement summary = PreviewSettlement.from(Collections.singletonList(card("a")));
        assertFalse(summary.canWithdraw(Wallet.empty(), 1_000));
        Wallet first = Wallet.empty().select(Bank.BLUE);
        for (long invalid : new long[]{-1000, 0, 999, 1001, 41_000, Long.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> summary.withdraw(first, invalid, 1));
        }
        Wallet changed = summary.withdraw(first, 15_000, 1).select(Bank.GREEN);
        assertEquals(25_000, summary.available(changed));
        assertEquals(Bank.BLUE, changed.history().get(0).bank());
        assertEquals(Bank.GREEN, changed.bank());
        Wallet spent = summary.withdraw(changed, 25_000, 2);
        assertEquals(0, summary.available(spent));
        assertFalse(summary.canWithdraw(spent, 1000));
        assertEquals(2, spent.history().size());
    }

    @Test public void incompleteOrReducedIncomeNeverAllowsAnotherWithdrawal() {
        Wallet wallet = Wallet.empty().select(Bank.BLUE);
        List<AppointmentRequest> rows = new ArrayList<>();
        for (int i = 0; i < 100; i++) rows.add(card("booking" + i));
        PreviewSettlement capped = PreviewSettlement.from(rows);
        assertTrue(capped.truncated());
        assertFalse(capped.canWithdraw(wallet, 1_000));
        Wallet spent = PreviewSettlement.from(Collections.singletonList(card("a"))).withdraw(wallet, 35_000, 1);
        assertFalse(PreviewSettlement.from(Collections.emptyList()).canWithdraw(spent, 1_000));
    }
}
