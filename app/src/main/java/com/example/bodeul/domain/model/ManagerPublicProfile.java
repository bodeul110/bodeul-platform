package com.example.bodeul.domain.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 배정된 예약에서 조회한 공개 정보다. 누적 동행 수와 편집 버전은 본인 조회에만 사용한다. */
public record ManagerPublicProfile(String name, String joinedAt, String photoUrl, String introduction,
                                   List<String> badges, Double temperature, Integer completedCount, long version,
                                   String portrait) {
    public static final int MAX_INTRODUCTION_LENGTH = 150;

    public ManagerPublicProfile(String name, String joinedAt, String photoUrl, String introduction,
                                List<String> badges, Double temperature, Integer completedCount, long version) {
        this(name, joinedAt, photoUrl, introduction, badges, temperature, completedCount, version, "");
    }

    public ManagerPublicProfile {
        badges = Collections.unmodifiableList(new ArrayList<>(badges));
    }

    @Override public String toString() {
        return "ManagerPublicProfile[비공개]";
    }
}
