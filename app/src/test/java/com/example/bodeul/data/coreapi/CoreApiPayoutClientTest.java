package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class CoreApiPayoutClientTest {
    private static final String REQUEST = "{\"revision\":2,\"bank\":\"BLUE\",\"history\":["
            + "{\"requestedAt\":15,\"confirmedAt\":0,\"amount\":1000,\"bank\":\"BLUE\"}]}";

    @Test public void pendingAndConfirmedAreTheSameDebitAndNoAccountOrConfirmationIsSent() throws Exception {
        Wallet empty = CoreApiPayoutClient.parse(new JSONObject("{\"revision\":0,\"bank\":null,\"history\":[]}"));
        JSONObject select = CoreApiPayoutClient.body(empty, Bank.BLUE, 0);
        assertEquals(2, select.length());
        assertEquals("BLUE", select.getString("bank"));
        assertFalse(select.has("amount"));
        Wallet start = empty.select(Bank.BLUE);
        JSONObject send = CoreApiPayoutClient.body(start, Bank.BLUE, 1000);
        assertEquals(3, send.length());
        assertEquals(1, send.getInt("revision"));
        Wallet pending = CoreApiPayoutClient.parse(new JSONObject(REQUEST));
        CoreApiPayoutClient.verifyChange(start, Bank.BLUE, 1000, pending);
        assertEquals(0, pending.history().get(0).confirmedAt());
        assertEquals(1000, pending.withdrawn());
        Wallet confirmed = CoreApiPayoutClient.parse(new JSONObject(REQUEST.replace(":2,", ":3,")
                .replace(":0,", ":17,")));
        assertEquals(17, confirmed.history().get(0).confirmedAt());
        assertEquals(pending.withdrawn(), confirmed.withdrawn());
        assertThrows(JSONException.class, () -> CoreApiPayoutClient.verifyChange(start, Bank.BLUE, 1000, confirmed));
        assertThrows(JSONException.class, () -> CoreApiPayoutClient.verifyChange(start, Bank.BLUE, 2000, pending));
    }

    @Test public void rejectsMalformedOrStaleState() {
        for (String bad : new String[]{REQUEST.replace("BLUE","other"), REQUEST.replace("1000","1.5"),
                REQUEST.replace("1000","\"1000\""), REQUEST.replace(":2,", ":1,"),
                REQUEST.replace(":0,", ":14,"), REQUEST.replace("1000","1500")}) {
            assertThrows(JSONException.class, () -> CoreApiPayoutClient.parse(new JSONObject(bad)));
        }
        assertThrows(JSONException.class, () -> CoreApiPayoutClient.body(Wallet.empty(), Bank.GREEN, 1000));
    }
}
