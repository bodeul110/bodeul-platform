package com.example.bodeul.domain.model;

public record MemberChoices(long revision, boolean collection, boolean promotions, boolean withdrawalRequested) {
    public enum Field { COLLECTION, PROMOTIONS, WITHDRAWAL }

    public MemberChoices {
        if (revision < 0 || (withdrawalRequested && (promotions || collection))) {
            throw new IllegalArgumentException("계정 선택 상태를 확인할 수 없습니다.");
        }
    }

    public boolean enabled(Field field) {
        return switch (field) {
            case COLLECTION -> collection;
            case PROMOTIONS -> promotions;
            case WITHDRAWAL -> withdrawalRequested;
        };
    }

    public boolean canChange(Field field) {
        return !withdrawalRequested || field == Field.WITHDRAWAL;
    }
}
