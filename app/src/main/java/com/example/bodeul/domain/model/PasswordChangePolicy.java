package com.example.bodeul.domain.model;

public final class PasswordChangePolicy {
    public enum Result { INCOMPLETE, EDGE_SPACE, TOO_SHORT, SAME, MISMATCH, VALID }

    private PasswordChangePolicy() {}

    public static Result validate(String current, String next, String repeat) {
        Result result = checkNewPassword(current, next);
        if (result != Result.VALID) return result;
        if (repeat == null || repeat.isEmpty()) return Result.INCOMPLETE;
        return next.equals(repeat) ? Result.VALID : Result.MISMATCH;
    }

    public static Result checkNewPassword(String current, String next) {
        if (current == null || current.isEmpty() || next == null || next.isEmpty()) {
            return Result.INCOMPLETE;
        }
        // 로그인 화면에서 잘려 나갈 공백을 비밀번호에 그대로 저장하지 않는다.
        if (!next.equals(next.trim())) return Result.EDGE_SPACE;
        if (next.codePointCount(0, next.length()) < 8) return Result.TOO_SHORT;
        if (next.equals(current)) return Result.SAME;
        return Result.VALID;
    }
}
