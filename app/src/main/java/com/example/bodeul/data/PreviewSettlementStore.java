package com.example.bodeul.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;
import android.util.Base64;

import com.example.bodeul.domain.model.PreviewSettlement.Bank;
import com.example.bodeul.domain.model.PreviewSettlement.Wallet;
import com.example.bodeul.domain.model.PreviewSettlement.Withdrawal;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 이전 검수본의 단말 연습 기록만 읽는다. 서버 원장에 이관하거나 새로 쓰지 않는다. */
public final class PreviewSettlementStore {
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();
    private static final int FORMAT = 1;
    private final File root;

    public PreviewSettlementStore(Context context) { root = context.getNoBackupFilesDir(); }

    public void load(String uid, RepositoryCallback<Wallet> callback) {
        Handler main = new Handler(Looper.getMainLooper());
        QUEUE.execute(() -> {
            try {
                if (uid == null || uid.trim().isEmpty()) throw new IOException();
                byte[] key = MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
                File file = new File(root, "preview-wallet-" + Base64.encodeToString(key,
                        Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
                AtomicFile storage = new AtomicFile(file);
                Wallet current = read(storage);
                main.post(() -> callback.onSuccess(current));
            } catch (Exception ignored) {
                main.post(() -> callback.onError("모의 정산 내역을 다시 확인해 주세요."));
            }
        });
    }

    private static Wallet read(AtomicFile storage) throws IOException {
        try (DataInputStream in = new DataInputStream(storage.openRead())) {
            if (in.readInt() != FORMAT) throw new IOException();
            long revision = in.readLong();
            Bank bank = Bank.valueOf(in.readUTF());
            int count = in.readInt();
            if (count < 0 || count > 5_000) throw new IOException();
            List<Withdrawal> history = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                history.add(new Withdrawal(in.readLong(), in.readLong(), Bank.valueOf(in.readUTF()), 0));
            }
            if (in.read() != -1) throw new IOException();
            Wallet wallet = new Wallet(revision, bank, history);
            wallet.withdrawn();
            return wallet;
        } catch (FileNotFoundException missing) {
            if (storage.getBaseFile().exists()) throw missing;
            return Wallet.empty();
        }
    }
}
