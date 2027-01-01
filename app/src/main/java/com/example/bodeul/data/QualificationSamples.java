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
import java.util.EnumMap;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** 본인 기기의 추가 자격 검수용 축소본. 실제 심사·공개 사진 저장소와 공유하지 않는다. */
public final class QualificationSamples {
    public enum Kind { CARE, PRIVATE, DEMENTIA }
    public static final int MAX_EDGE = 192;
    private static final String ALIAS = "bodeul-preview-qualification-v1";
    private static final String PROVIDER = "AndroidKeyStore";
    private static final Object FILE_LOCK = new Object();
    private static final int IV_SIZE = 12;
    private static QualificationSamples active;
    private final String owner;
    private final EnumMap<Kind, Bitmap> samples = new EnumMap<>(Kind.class);

    private QualificationSamples(String owner) { this.owner = owner; }

    public static synchronized QualificationSamples forOwner(String uid) {
        if (uid == null || uid.trim().isEmpty()) throw new IllegalArgumentException("매니저 로그인이 필요합니다.");
        if (active == null || !uid.equals(active.owner)) {
            clear();
            active = new QualificationSamples(uid);
        }
        return active;
    }

    public static synchronized void clear() {
        if (active != null) active.samples.clear();
        active = null;
    }

    public Bitmap get(Kind key) {
        synchronized (QualificationSamples.class) { return this == active ? samples.get(key) : null; }
    }

    @WorkerThread
    public void load(Context context) throws GeneralSecurityException, IOException {
        synchronized (FILE_LOCK) {
            synchronized (QualificationSamples.class) { if (this != active) return; }
            EnumMap<Kind, Bitmap> restored = new EnumMap<>(Kind.class);
            for (Kind item : Kind.values()) {
                String id = sampleId(item);
                AtomicFile file = new AtomicFile(new File(context.getNoBackupFilesDir(), id));
                try (var input = file.openRead()) {
                    long size = input.getChannel().size();
                    if (size <= IV_SIZE + 16 || size > 192 * 1024) throw new IOException();
                    byte[] blob = new byte[(int) size];
                    new java.io.DataInputStream(input).readFully(blob);
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE, secret(false), new GCMParameterSpec(128, blob, 0, IV_SIZE));
                    cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
                    byte[] png = cipher.doFinal(blob, IV_SIZE, blob.length - IV_SIZE);
                    Bitmap decoded = BitmapFactory.decodeByteArray(png, 0, png.length);
                    checkSize(decoded);
                    restored.put(item, decoded);
                } catch (FileNotFoundException missing) {
                    if (file.getBaseFile().exists()) throw missing;
                }
            }
            synchronized (QualificationSamples.class) {
                if (this != active) return;
                samples.clear();
                samples.putAll(restored);
            }
        }
    }

    @WorkerThread
    public void set(Context context, Kind item, Bitmap image) throws GeneralSecurityException, IOException {
        synchronized (FILE_LOCK) {
            synchronized (QualificationSamples.class) { if (this != active) return; }
            String id = sampleId(item);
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
            synchronized (QualificationSamples.class) {
                if (this != active) return;
                if (image == null) samples.remove(item);
                else samples.put(item, image);
            }
        }
    }

    private static void checkSize(Bitmap bitmap) throws IOException {
        if (bitmap == null || Math.max(bitmap.getWidth(), bitmap.getHeight()) > MAX_EDGE) throw new IOException();
    }

    private String sampleId(Kind item) throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest((owner + ":" + item.name()).getBytes(StandardCharsets.UTF_8));
        return ALIAS + "-" + Base64.encodeToString(hash, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static SecretKey secret(boolean create) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(PROVIDER);
        store.load(null);
        SecretKey key = (SecretKey) store.getKey(ALIAS, null);
        if (key != null) return key;
        if (!create) throw new GeneralSecurityException();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return generator.generateKey();
    }
}
