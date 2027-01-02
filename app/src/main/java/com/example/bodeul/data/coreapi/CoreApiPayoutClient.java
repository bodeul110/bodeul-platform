package com.example.bodeul.data.coreapi;

import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.PreviewSettlement;
import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.PreviewSettlement.Withdrawal;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 개발 API에서만 가상 계좌와 신청 상태를 교환한다. 앱은 완료 여부를 전송할 수 없다. */
final class CoreApiPayoutClient {
    private static final String PATH = "/api/appointments/manager-matches/preview-payouts";
    private final CoreApiAuthenticatedClient http;

    CoreApiPayoutClient(CoreApiAuthenticatedClient http) {
        this.http = http;
    }

    void read(String uid, RepositoryCallback<Wallet> callback) {
        http.executeForAccount(uid, (token, check) -> parse(http.requestJson("GET", PATH, null, token, check)),
                callback, "모의 정산 내역을 확인하지 못했습니다.", "본인 모의 정산 조회");
    }

    void save(String uid, Wallet expected, Bank bank, long amount, RepositoryCallback<Wallet> callback) {
        http.executeForAccount(uid, (token, check) -> {
            JSONObject body = body(expected, bank, amount);
            Wallet wallet = parse(http.requestJson("POST", PATH, body, token, check));
            verifyChange(expected, bank, amount, wallet);
            return wallet;
        }, callback, "신청 여부를 출금 내역에서 확인해 주세요.", "본인 모의 정산 변경");
    }

    static JSONObject body(Wallet expected, Bank bank, long amount) throws JSONException {
        if (bank == null || expected.revision() == Long.MAX_VALUE
                || (amount != 0 && (bank != expected.bank() || !PreviewSettlement.validAmount(amount)))) throw invalid();
        JSONObject body = new JSONObject().put("revision", expected.revision()).put("bank", bank.name());
        if (amount != 0) body.put("amount", amount);
        return body;
    }

    static void verifyChange(Wallet previous, Bank bank, long amount, Wallet result) throws JSONException {
        int added = amount == 0 ? 0 : 1;
        if (result.revision() != previous.revision() + 1 || result.bank() != bank
                || result.history().size() != previous.history().size() + added
                || !result.history().subList(added, result.history().size()).equals(previous.history())) throw invalid();
        if (added == 1) {
            Withdrawal entry = result.history().get(0);
            if (entry.bank() != bank || entry.amount() != amount || entry.confirmedAt() != 0) throw invalid();
        }
    }

    static Wallet parse(JSONObject response) throws JSONException {
        long revision = number(response, "revision");
        JSONArray history = response.getJSONArray("history");
        if (revision < 0 || history.length() > 5000) throw invalid();
        if (revision == 0) {
            if (history.length() != 0 || !response.isNull("bank")) throw invalid();
            return Wallet.empty();
        }
        try {
            List<Withdrawal> entries = new ArrayList<>();
            long changes = 1;
            for (int i = 0; i < history.length(); i++) {
                JSONObject item = history.getJSONObject(i);
                long confirmed = number(item, "confirmedAt");
                entries.add(new Withdrawal(number(item, "requestedAt"), number(item, "amount"),
                        Bank.valueOf(item.getString("bank")), confirmed));
                changes += confirmed == 0 ? 1 : 2;
            }
            if (revision < changes) throw invalid();
            Wallet result = new Wallet(revision, Bank.valueOf(response.getString("bank")), entries);
            result.withdrawn();
            return result;
        } catch (IllegalArgumentException | ArithmeticException malformed) {
            throw invalid();
        }
    }

    private static long number(JSONObject value, String name) throws JSONException {
        Object field = value.get(name);
        if (!(field instanceof Integer || field instanceof Long)) throw invalid();
        return ((Number) field).longValue();
    }

    private static JSONException invalid() { return new JSONException("모의 정산 상태를 다시 확인해 주세요."); }
}
