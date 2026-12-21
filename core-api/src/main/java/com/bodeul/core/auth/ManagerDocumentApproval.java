package com.bodeul.core.auth;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.FieldMask;
import com.google.cloud.firestore.Firestore;

/** 자격 서류 원본을 읽거나 승인 결과를 캐시하지 않는다. */
public final class ManagerDocumentApproval {

    private static final FieldMask APPROVAL_FIELDS = FieldMask.of("role", "managerDocumentStatus");
    private final Supplier<Firestore> firestore;

    ManagerDocumentApproval(Supplier<Firestore> firestore) {
        this.firestore = firestore;
    }

    public boolean approved(String uid) {
        if (uid == null || uid.isBlank() || uid.contains("/") || uid.length() > 128) return false;
        try {
            Firestore db = firestore.get();
            var user = db.collection("users").document(uid);
            var snapshot = db.getAll(new DocumentReference[] {user}, APPROVAL_FIELDS)
                    .get(5, TimeUnit.SECONDS).getFirst();
            return snapshot.exists() && "MANAGER".equals(snapshot.get("role"))
                    && "APPROVED".equals(snapshot.get("managerDocumentStatus"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new FirebaseAccountStatus.UnavailableException();
        } catch (ExecutionException | TimeoutException | RuntimeException unavailable) {
            throw new FirebaseAccountStatus.UnavailableException();
        }
    }
}
