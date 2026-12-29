package com.bodeul.core.auth;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/** 요청 화면이 만든 일회용 공개키에만 재설정 정보를 전달한다. */
final class RecoveryDevice {
    private final RSAPublicKey key;

    private RecoveryDevice(RSAPublicKey key) {
        this.key = key;
    }

    static RecoveryDevice parse(String encoded) {
        if (encoded == null || encoded.length() > 512) return null;
        try {
            var spec = new X509EncodedKeySpec(Base64.getDecoder().decode(encoded));
            var key = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
            if (key.getModulus().bitLength() != 2048 || !BigInteger.valueOf(65537).equals(key.getPublicExponent())) {
                return null;
            }
            return new RecoveryDevice(key);
        } catch (GeneralSecurityException | IllegalArgumentException invalid) {
            return null;
        }
    }

    String encoded() {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    String seal(String action) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return Base64.getEncoder().encodeToString(cipher.doFinal(action.getBytes(StandardCharsets.UTF_8)));
    }
}
