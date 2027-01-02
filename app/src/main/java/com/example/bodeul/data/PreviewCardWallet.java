package com.example.bodeul.data;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.Nullable;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** 환자별 기기 내 모의 결제 수단. 카드사 순번과 생성한 뒷자리만 사용하며 첫 항목이 기본 카드다. */
public final class PreviewCardWallet {
    public static final int LIMIT = 10;
    private final SharedPreferences store;
    private final String[] issuers;
    private final Context context;

    public record Card(String id, int issuer, String digits) {
        private String encode() { return id + ":" + issuer + ":" + digits; }
    }

    @Nullable public static PreviewCardWallet open(Context context, User owner) {
        if (!BuildConfig.DEBUG || !BuildConfig.INTEGRATED_PREVIEW || owner == null
                || owner.getRole() != UserRole.PATIENT || owner.getId() == null
                || owner.getId().trim().isEmpty()) return null;
        return new PreviewCardWallet(context.getApplicationContext(), owner.getId());
    }

    private PreviewCardWallet(Context context, String userId) {
        this.context = context;
        issuers = context.getResources().getStringArray(R.array.preview_card_issuers);
        store = context.getSharedPreferences("preview_cards_" + android.net.Uri.encode(userId), Context.MODE_PRIVATE);
    }

    public String label(Card card) {
        return context.getString(R.string.preview_card_label, issuers[card.issuer()], card.digits());
    }

    @Nullable private Card decode(String encoded) {
        String[] parts = encoded.split(":");
        if (parts.length != 3 || !parts[0].matches("[a-f0-9-]{36}")
                || !parts[1].matches("[0-9]{1,2}") || !parts[2].matches("[0-9]{4}")) return null;
        int index = Integer.parseInt(parts[1]);
        return index < issuers.length ? new Card(parts[0], index, parts[2]) : null;
    }

    public List<Card> cards() {
        List<Card> cards = new ArrayList<>();
        for (String entry : store.getString("cards", "").split(",")) {
            Card card = decode(entry);
            if (card != null) cards.add(card);
        }
        return cards;
    }

    @Nullable public Card find(@Nullable String id) {
        for (Card card : cards()) if (card.id().equals(id)) return card;
        return null;
    }

    public Card issue(int issuer) {
        String digits;
        List<Card> current = cards();
        do {
            digits = String.format(Locale.ROOT, "%04d", ThreadLocalRandom.current().nextInt(10000));
        } while (contains(current, issuer, digits));
        return new Card(UUID.randomUUID().toString(), issuer, digits);
    }

    private boolean contains(List<Card> current, int issuer, String digits) {
        for (Card card : current) if (card.issuer() == issuer && card.digits().equals(digits)) return true;
        return false;
    }

    public boolean save(@Nullable Card previous, Card next, boolean primary) {
        List<Card> current = cards();
        int index = previous == null ? current.size() : current.indexOf(previous);
        if (index < 0 || !next.equals(decode(next.encode()))) return false;
        if (previous != null) current.remove(index);
        if (current.size() >= LIMIT || contains(current, next.issuer(), next.digits())) return false;
        current.add(primary ? 0 : index, next);
        persist(current);
        return true;
    }

    public boolean remove(Card card) {
        List<Card> current = cards();
        // 창을 연 뒤 다른 화면에서 기본 카드를 변경했을 수 있다.
        int index = current.indexOf(card);
        if (index <= 0) return false;
        current.remove(index);
        persist(current);
        return true;
    }

    private void persist(List<Card> cards) {
        List<String> encoded = new ArrayList<>();
        for (Card card : cards) encoded.add(card.encode());
        store.edit().putString("cards", android.text.TextUtils.join(",", encoded)).apply();
    }

    // 예약이 성공한 뒤에만 연결한다. 기본 카드 변경·삭제는 기존 신청의 표시를 바꾸지 않는다.
    public void record(String bookingId, Card card) {
        if (card != null && bookingId != null && !bookingId.isEmpty() && !store.contains("receipt:" + bookingId)) {
            store.edit().putString("receipt:" + bookingId, card.encode()).apply();
        }
    }

    @Nullable public String receipt(String bookingId) {
        Card card = decode(store.getString("receipt:" + bookingId, ""));
        return card == null ? null : label(card);
    }
}
