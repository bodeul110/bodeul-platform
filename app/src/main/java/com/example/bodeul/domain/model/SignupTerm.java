package com.example.bodeul.domain.model;

/** 순서는 가입 화면, 키는 약관 선택 내역에 사용한다. */
public enum SignupTerm {
    PRIVACY("privacy", true),
    SERVICE("service", true),
    SENSITIVE("sensitive", true),
    LOCATION("location", true),
    COLLECTION("optionalCollection", false),
    PROMOTIONS("promotions", false);

    public final String key;
    public final boolean required;

    SignupTerm(String key, boolean required) {
        this.key = key;
        this.required = required;
    }

    public static boolean requiredAccepted(java.util.Set<SignupTerm> choices) {
        for (SignupTerm term : values()) {
            if (term.required && !choices.contains(term)) return false;
        }
        return true;
    }
}
