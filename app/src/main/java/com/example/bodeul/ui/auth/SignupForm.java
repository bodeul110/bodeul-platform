package com.example.bodeul.ui.auth;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

final class SignupForm {
    static final long CODE_LIFETIME = TimeUnit.MINUTES.toMillis(3);
    static final long RETRY_DELAY = TimeUnit.SECONDS.toMillis(30);
    static final long VERIFIED_LIFETIME = TimeUnit.MINUTES.toMillis(10);

    private SignupForm() {}

    static String phone(String input) {
        String digits = input.trim().replace("-", "").replace(" ", "");
        if (digits.startsWith("+82")) digits = "0" + digits.substring(3);
        return digits.matches("010[0-9]{8}") ? digits : "";
    }

    static boolean validCode(String input) {
        return input.matches("[0-9]{6}");
    }

    static boolean validPassword(String input) {
        return input.codePointCount(0, input.length()) >= 8 && !input.trim().isEmpty();
    }

    static int secondsLeft(long deadline, long now) {
        return (int) ((Math.max(0, deadline - now) + 999) / 1000);
    }

    static String remaining(long deadline, long now) {
        int seconds = secondsLeft(deadline, now);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
