package com.example.bodeul.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Intent;

import org.junit.Test;

public class ClientSupportLaunchTest {
    private static final String ID = "aBcDeFgHiJ0123456789";

    private static Intent notification(String id) {
        return new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .putExtra("type", "client_support_answered")
                .putExtra("supportRequestId", id)
                .putExtra("appointmentRequestId", "other");
    }

    @Test public void acceptsOnlyAnAnswerWithAFirestoreDocumentId() {
        assertEquals(ID, ClientSupportPushContract.launchRequestId(notification(ID)));
        assertNull(ClientSupportPushContract.launchRequestId(null));
        assertNull(ClientSupportPushContract.launchRequestId(notification(null)));
        assertNull(ClientSupportPushContract.launchRequestId(notification(ID + "/other")));
        assertNull(ClientSupportPushContract.launchRequestId(notification("")));
        assertNull(ClientSupportPushContract.launchRequestId(notification(ID).putExtra("type", "other")));
        assertNull(ClientSupportPushContract.launchRequestId(notification(ID).setAction(Intent.ACTION_VIEW)));
    }

    @Test public void returningFromRecentAppsDoesNotReopenTheAnswer() {
        Intent restored = notification(ID).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY);
        assertNull(ClientSupportPushContract.launchRequestId(restored));
    }
}
