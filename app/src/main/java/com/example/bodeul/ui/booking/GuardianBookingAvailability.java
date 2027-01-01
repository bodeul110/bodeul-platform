package com.example.bodeul.ui.booking;

import android.content.Context;
import android.os.Build;
import com.example.bodeul.R;

final class GuardianBookingAvailability {
    private GuardianBookingAvailability() { }

    static boolean enabled(Context context) {
        return supports(Build.VERSION.SDK_INT, context.getResources().getBoolean(R.bool.bodeul_guardian_booking_inbox_enabled));
    }

    static boolean supports(int sdk, boolean featureEnabled) {
        return sdk >= Build.VERSION_CODES.N && featureEnabled;
    }
}
