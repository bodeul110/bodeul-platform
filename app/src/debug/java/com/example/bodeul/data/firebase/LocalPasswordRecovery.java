package com.example.bodeul.data.firebase;

import android.content.Context;

import com.google.firebase.auth.FirebaseAuth;

import org.json.JSONObject;

public final class LocalPasswordRecovery extends FirebaseCodeRecovery {
    public LocalPasswordRecovery(Context context) {
        super(FirebaseAuth.getInstance(FirebasePhoneSignup.localApp(context)));
    }

    @Override public boolean localOnly() { return true; }

    @Override protected JSONObject exchange(String path, JSONObject body) throws Exception {
        return LocalRecoveryMailbox.exchange(path, body);
    }
}
