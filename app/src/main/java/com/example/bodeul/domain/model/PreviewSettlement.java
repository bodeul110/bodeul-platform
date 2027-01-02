package com.example.bodeul.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 예약자·병원·계좌 정보 없이 개발용 모의 결제와 출금만 집계한다. */
public final class PreviewSettlement {
    public enum Bank { BLUE, GREEN, ORANGE, PURPLE }
    public record Income(String meeting, boolean card, int amount) {}
    public record Withdrawal(long time, long amount, Bank bank, long confirmedAt) {
        public Withdrawal {
            if (time <= 0 || bank == null || !validAmount(amount) || (confirmedAt != 0 && confirmedAt < time)) {
                throw new IllegalArgumentException();
            }
        }
    }
    public record Wallet(long revision, Bank bank, List<Withdrawal> history) {
        public Wallet {
            if (revision < history.size()) throw new IllegalArgumentException();
            history = Collections.unmodifiableList(new ArrayList<>(history));
        }

        public static Wallet empty() { return new Wallet(0, null, Collections.emptyList()); }

        public Wallet select(Bank next) {
            if (next == null) throw new IllegalArgumentException();
            return new Wallet(revision + 1, next, history);
        }

        public long withdrawn() {
            long sum = 0;
            for (Withdrawal w : history) {
                sum = Math.addExact(sum, w.amount);
            }
            return sum;
        }
    }

    private final List<Income> incomes;
    private final long total;
    private final boolean truncated;

    private PreviewSettlement(List<Income> incomes, long total, boolean truncated) {
        this.incomes = Collections.unmodifiableList(incomes);
        this.total = total;
        this.truncated = truncated;
    }

    public List<Income> incomes() { return incomes; }
    public boolean truncated() { return truncated; }
    public long available(Wallet wallet) { return total - wallet.withdrawn(); }

    public static boolean validAmount(long amount) {
        return amount >= 1_000 && amount % 1_000 == 0;
    }

    public boolean canWithdraw(Wallet wallet, long amount) {
        return !truncated && wallet.bank != null && validAmount(amount) && amount <= available(wallet);
    }

    public Wallet withdraw(Wallet wallet, long amount, long now) {
        if (!canWithdraw(wallet, amount) || now <= 0) throw new IllegalArgumentException();
        List<Withdrawal> history = new ArrayList<>(wallet.history);
        history.add(0, new Withdrawal(now, amount, wallet.bank, 0));
        return new Wallet(wallet.revision + 1, wallet.bank, history);
    }

    // Core가 인증된 매니저 UUID로 제한한 응답이다. Firebase UID는 내부 UUID와 직접 비교할 수 없다.
    public static PreviewSettlement from(List<AppointmentRequest> rows) {
        if (rows == null || rows.size() > 100) throw new IllegalArgumentException();
        List<Income> incomes = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        String manager = null;
        long total = 0;
        for (AppointmentRequest row : rows) {
            if (row == null || row.getId() == null || row.getId().trim().isEmpty()
                    || !ids.add(row.getId()) || row.getManagerUserId() == null
                    || row.getManagerUserId().trim().isEmpty()
                    || (manager != null && !manager.equals(row.getManagerUserId()))) {
                throw new IllegalArgumentException();
            }
            manager = row.getManagerUserId();
            if (row.getStatus() != AppointmentStatus.COMPLETED) continue;
            boolean card = "PREVIEW_CARD_SIMULATED".equals(row.getPaymentStatusCode());
            boolean deposit = "PREVIEW_DEPOSIT_SIMULATED".equals(row.getPaymentStatusCode());
            if (!card && !deposit) continue;
            if (!(card ? "CARD" : "BANK_TRANSFER").equals(row.getPaymentMethodCode())
                    || row.getFinalPrice() <= 0 || row.getAppointmentAt() == null
                    || !row.getAppointmentAt().matches("[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01]) ([01][0-9]|2[0-3]):[0-5][0-9]")) {
                throw new IllegalArgumentException();
            }
            incomes.add(new Income(row.getAppointmentAt(), card, row.getFinalPrice()));
            total += row.getFinalPrice();
        }
        incomes.sort(Comparator.comparing(Income::meeting).reversed());
        // 내 예약은 100건까지다. 일부만 조회됐을 가능성이 있으면 잔액을 확정하지 않는다.
        return new PreviewSettlement(incomes, total, rows.size() == 100);
    }
}
