package com.example.bodeul.data.firebase;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.domain.model.SupportPhoto;
import com.google.firebase.firestore.Blob;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.Map;

/** 개발 프로젝트의 통합 빌드에서만 사진과 답변 확인 저장을 허용한다. */
final class FirebaseSupportPreview {
    private static final String FIELD = "previewPhotoJpeg";
    private FirebaseSupportPreview() { }

    static boolean enabled(FirebaseFirestore firestore) {
        return BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW
                && "bodeul-dev".equals(firestore.getApp().getOptions().getProjectId());
    }

    static boolean attach(FirebaseFirestore firestore, Map<String, Object> document, SupportPhoto photo) {
        if (photo == null) return true;
        if (!enabled(firestore)) return false;
        document.put(FIELD, Blob.fromBytes(photo.bytes()));
        return true;
    }

    static SupportPhoto read(FirebaseFirestore firestore, DocumentSnapshot snapshot) {
        if (!enabled(firestore)) return null;
        Object value = snapshot.get(FIELD);
        return value instanceof Blob blob ? SupportPhoto.fromJpeg(blob.toBytes()) : null;
    }
}
