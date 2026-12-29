package com.example.bodeul.data.coreapi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import android.util.Base64;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

@RunWith(AndroidJUnit4.class)
public final class RecoveryDeviceKeyTest {
    @Test public void onlyRequestingScreenCanReadTheResetAction() throws Exception {
        var device = new RecoveryDeviceKey();
        var spec = new X509EncodedKeySpec(Base64.decode(device.encoded(), Base64.NO_WRAP));
        var publicKey = KeyFactory.getInstance("RSA").generatePublic(spec);
        var sender = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        sender.init(Cipher.ENCRYPT_MODE, publicKey, new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        String sealed = Base64.encodeToString(sender.doFinal("test-action".getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        assertEquals("test-action", device.open(sealed));
        var other = new RecoveryDeviceKey();
        assertThrows(GeneralSecurityException.class, () -> other.open(sealed));
    }
}
