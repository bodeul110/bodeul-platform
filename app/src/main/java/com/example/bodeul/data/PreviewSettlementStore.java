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
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;

/** 개발 기기 전용. 수익·회원 정보·예약은 저장하지 않고 모의 출금 시각·금액·가상 계좌만 남긴다. */
public final class PreviewSettlementStore {
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();
    private static final int FORMAT = 1;
    private final File root;

    public PreviewSettlementStore(Context context) { root = context.getNoBackupFilesDir(); }

    public void load(String uid, RepositoryCallback<Wallet> callback) {
        execute(uid, null, null, callback);
    }

    public void update(String uid, Wallet expected, UnaryOperator<Wallet> change, RepositoryCallback<Wallet> callback) {
        if (expected == null || change == null) throw new IllegalArgumentException();
        execute(uid, expected, change, callback);
    }

    // 같은 기기에서 여러 화면이 동시에 신청해도 먼저 처리된 버전만 저장한다.
    private void execute(String uid, Wallet expected, UnaryOperator<Wallet> change, RepositoryCallback<Wallet> callback) {
        Handler main = new Handler(Looper.getMainLooper());
        QUEUE.execute(() -> {
            try {
                if (uid == null || uid.trim().isEmpty()) throw new IOException();
                byte[] key = MessageDigest.getInstance("SHA-256").digest(uid.getBytes(StandardCharsets.UTF_8));
                File file = new File(root, "preview-wallet-" + Base64.encodeToString(key,
                        Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING));
                AtomicFile storage = new AtomicFile(file);
                Wallet current = read(storage);
                if (change == null) {
                    main.post(() -> callback.onSuccess(current));
                    return;
                }
                if (!current.equals(expected)) throw new IOException();
                Wallet next = change.apply(current);
                if (next.revision() != current.revision() + 1 || next.bank() == null) throw new IOException();
                save(storage, next);
                if (!next.equals(read(storage))) throw new IOException();
                main.post(() -> callback.onSuccess(next));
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
                history.add(new Withdrawal(in.readLong(), in.readLong(), Bank.valueOf(in.readUTF())));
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

    private static void save(AtomicFile storage, Wallet wallet) throws IOException {
        if (wallet.history().size() > 5_000) throw new IOException();
        FileOutputStream stream = storage.startWrite();
        try {
            DataOutputStream out = new DataOutputStream(stream);
            out.writeInt(FORMAT);
            out.writeLong(wallet.revision());
            out.writeUTF(wallet.bank().name());
            out.writeInt(wallet.history().size());
            for (Withdrawal item : wallet.history()) {
                out.writeLong(item.time());
                out.writeLong(item.amount());
                out.writeUTF(item.bank().name());
            }
            out.flush();
            storage.finishWrite(stream);
        } catch (IOException | RuntimeException failure) {
            storage.failWrite(stream);
            throw failure;
        }
    }
}
