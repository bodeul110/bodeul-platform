package com.example.bodeul.data;

import android.graphics.Bitmap;
import androidx.annotation.Nullable;

/** 개발 서버에서 확인한 본인의 선택 증빙 한 건. 철회된 항목은 버전만 이어 가고 이미지는 비운다. */
public record QualificationReview(QualificationSamples.Kind kind, Status status, long version,
                                  @Nullable Bitmap image, String updatedAt) {
    public enum Status { PENDING, APPROVED, REJECTED, REMOVED }

    @Override public String toString() { return "QualificationReview[비공개]"; }
}
