package com.example.bodeul.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import androidx.annotation.WorkerThread;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 원본 파일과 촬영 정보 없이, 계정·용도에 묶인 축소본 한 장만 앱의 백업 제외 공간에 둔다. */
final class DevicePreviewStore {
    private static final String PROVIDER = "AndroidKeyStore";
    private static final int IV_SIZE = 12;
    private final String alias;
    private final int maxEdge;

    DevicePreviewStore(String alias, int maxEdge) {
        this.alias = alias;
        this.maxEdge = maxEdge;
    }

    @WorkerThread
    synchronized Bitmap load(Context context, String uid, String slot) throws GeneralSecurityException, IOException {
        String id = id(uid, slot);
        AtomicFile file = new AtomicFile(new File(context.getNoBackupFilesDir(), id));
        try (var input = file.openRead()) {
            long size = input.getChannel().size();
            if (size <= IV_SIZE + 16 || size > maxEdge * maxEdge * 5 + 8192) throw new IOException();
            byte[] blob = new byte[(int) size];
            new java.io.DataInputStream(input).readFully(blob);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secret(false), new GCMParameterSpec(128, blob, 0, IV_SIZE));
            cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
            byte[] png = cipher.doFinal(blob, IV_SIZE, blob.length - IV_SIZE);
            Bitmap decoded = BitmapFactory.decodeByteArray(png, 0, png.length);
            checkSize(decoded);
            return decoded;
        } catch (FileNotFoundException missing) {
            if (file.getBaseFile().exists()) throw missing;
            return null;
        }
    }

    @WorkerThread
    synchronized void save(Context context, String uid, String slot, Bitmap image)
            throws GeneralSecurityException, IOException {
        String id = id(uid, slot);
        AtomicFile file = new AtomicFile(new File(context.getNoBackupFilesDir(), id));
        if (image == null) {
            file.delete();
            if (file.getBaseFile().exists()) throw new IOException();
        } else {
            checkSize(image);
            // 파일 자체나 촬영 메타데이터 없이 미리보기 픽셀만 새 PNG로 만든다.
            var png = new ByteArrayOutputStream();
            if (!image.compress(Bitmap.CompressFormat.PNG, 100, png)) throw new IOException();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secret(true));
            cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(png.toByteArray());
            if (cipher.getIV().length != IV_SIZE) throw new GeneralSecurityException();
            var stream = file.startWrite();
            try {
                stream.write(cipher.getIV());
                stream.write(encrypted);
                file.finishWrite(stream);
            } catch (IOException | RuntimeException failed) {
                file.failWrite(stream);
                throw failed;
            }
        }
    }

    AtomicFile file(Context context, String uid, String slot) throws GeneralSecurityException {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), id(uid, slot)));
    }

    private void checkSize(Bitmap bitmap) throws IOException {
        if (bitmap == null || Math.max(bitmap.getWidth(), bitmap.getHeight()) > maxEdge) throw new IOException();
    }

    private String id(String owner, String slot) throws GeneralSecurityException {
        if (owner == null || owner.trim().isEmpty()) throw new GeneralSecurityException();
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest((owner + ":" + slot).getBytes(StandardCharsets.UTF_8));
        return alias + "-" + Base64.encodeToString(hash, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private SecretKey secret(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(alias, null);
        if (key != null) return key;
        if (!create) throw new GeneralSecurityException();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
}
