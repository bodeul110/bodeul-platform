package com.bodeul.core.auth;

import java.util.List;

import com.google.api.core.ApiFutures;
import com.google.cloud.firestore.CollectionReference;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.FieldMask;
import com.google.cloud.firestore.Firestore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.refEq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ManagerDocumentApprovalTests {
    private final Firestore database = mock(Firestore.class);
    private final ManagerDocumentApproval approval = new ManagerDocumentApproval(() -> database);

    @Test
    void onlyCurrentApprovalForTheManagerIsAccepted() {
        DocumentReference manager = user();
        DocumentSnapshot snapshot = mock(DocumentSnapshot.class);
        when(database.getAll(aryEq(new DocumentReference[] {manager}), refEq(FieldMask.of("role", "managerDocumentStatus"))))
                .thenReturn(ApiFutures.immediateFuture(List.of(snapshot)));
        when(snapshot.exists()).thenReturn(true);
        when(snapshot.get("role")).thenReturn("MANAGER");
        when(snapshot.get("managerDocumentStatus")).thenReturn("APPROVED", "PENDING_REVIEW", "REJECTED", null);
        assertThat(approval.approved("manager")).isTrue();
        assertThat(approval.approved("manager")).isFalse();
        assertThat(approval.approved("manager")).isFalse();
        assertThat(approval.approved("manager")).isFalse();
        when(snapshot.get("role")).thenReturn("PATIENT");
        when(snapshot.get("managerDocumentStatus")).thenReturn("APPROVED");
        assertThat(approval.approved("manager")).isFalse();
        when(snapshot.exists()).thenReturn(false);
        assertThat(approval.approved("manager")).isFalse();
    }

    @Test
    void errorsDoNotGrantAccessOrExposeTheFirestoreMessage() {
        DocumentReference manager = user();
        when(database.getAll(aryEq(new DocumentReference[] {manager}), refEq(FieldMask.of("role", "managerDocumentStatus"))))
                .thenReturn(ApiFutures.immediateFailedFuture(new IllegalStateException("internal")));
        assertThatThrownBy(() -> approval.approved("manager"))
                .isInstanceOf(FirebaseAccountStatus.UnavailableException.class)
                .hasNoCause();
        var missingProject = new FirebaseAdminConfiguration().managerDocumentApproval("");
        assertThatThrownBy(() -> missingProject.approved("manager"))
                .isInstanceOf(FirebaseAccountStatus.UnavailableException.class);
    }

    @Test
    void invalidUidNeverReadsADocument() {
        assertThat(approval.approved(null)).isFalse();
        assertThat(approval.approved(" ")).isFalse();
        assertThat(approval.approved("a/b/c")).isFalse();
        assertThat(approval.approved("a".repeat(129))).isFalse();
        verifyNoInteractions(database);
    }

    private DocumentReference user() {
        var collection = mock(CollectionReference.class);
        var user = mock(DocumentReference.class);
        when(database.collection("users")).thenReturn(collection);
        when(collection.document("manager")).thenReturn(user);
        return user;
    }
}
