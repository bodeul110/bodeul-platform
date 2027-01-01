package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.ui.booking.BookingStatusActivity;
import com.example.bodeul.ui.manager.ManagerAssignmentActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;

@RunWith(AndroidJUnit4.class)
public class AppointmentInboxFigmaTest {
    private ActivityScenario<AppointmentInboxPreviewActivity> launch(String mode) {
        return ActivityScenario.launch(new Intent(ApplicationProvider.getApplicationContext(),
                AppointmentInboxPreviewActivity.class).putExtra("mode", mode));
    }

    @Test public void rolesLimitDepositAndRouteToBookingOrAssignment() throws Exception {
        for (String mode : new String[]{"patient", "guardian", "manager", "release"}) {
            try (var scenario = launch(mode)) {
                onView(withId(R.id.inboxList)).check(matches(isDisplayed()));
                capture(mode);
                scenario.onActivity(a -> {
                    ListView list = a.findViewById(R.id.inboxList);
                    assertEquals("patient".equals(mode) ? 5 : 4, list.getCount());
                    float density = a.getResources().getDisplayMetrics().density;
                    assertEquals(15, list.getPaddingStart() / density, 1);
                    assertEquals(10, list.getDividerHeight() / density, 1);
                    assertTrue(a.findViewById(R.id.inboxBack).getWidth() / density >= 47);
                    for (int index = 0; index < list.getChildCount(); index++) {
                        View row = list.getChildAt(index);
                        assertTrue(row.getHeight() / density >= 99);
                        assertNotNull(row.getContentDescription());
                        for (int id : new int[]{R.id.noticeCategory, R.id.noticeMessage, R.id.noticeTime}) {
                            TextView text = row.findViewById(id);
                            assertTrue(ColorUtils.calculateContrast(text.getCurrentTextColor(),
                                    a.getColor(R.color.final_input_surface)) >= 4.5);
                            assertTrue(text.getLayout().getHeight() <= text.getHeight() + 1);
                            assertEquals(text.getText().length(),
                                    text.getLayout().getLineEnd(text.getLineCount() - 1));
                            for (int line = 0; line < text.getLineCount(); line++) {
                                assertEquals(0, text.getLayout().getEllipsisCount(line));
                                float visibleWidth = text.getLayout().getLineMax(line);
                                assertTrue("표시 폭 " + visibleWidth + " / " + text.getWidth() + " 줄 " + line,
                                        visibleWidth <= text.getWidth() + 1);
                            }
                        }
                    }
                });
                scenario.onActivity(a -> {
                    ListView list = a.findViewById(R.id.inboxList);
                    list.performItemClick(list.getChildAt(0), 0, 0);
                    assertNotNull(a.target);
                    if ("manager".equals(mode)) {
                        assertEquals(ManagerAssignmentActivity.class.getName(), a.target.getComponent().getClassName());
                        assertEquals(AppointmentInboxPreviewActivity.ID, a.target.getStringExtra("assignment.requestId"));
                        assertEquals(1, a.target.getExtras().size());
                        list.performItemClick(list.getAdapter().getView(1, null, list), 1, 1);
                        assertEquals(ManagerAssignmentActivity.class.getName(), a.target.getComponent().getClassName());
                        assertEquals(AppointmentInboxPreviewActivity.OTHER_ID, a.target.getStringExtra("assignment.requestId"));
                    } else {
                        assertEquals(BookingStatusActivity.class.getName(), a.target.getComponent().getClassName());
                        assertEquals(AppointmentInboxPreviewActivity.ID, a.target.getStringExtra("requestId"));
                    }
                });
            }
        }
    }

    @Test public void noResultsAndErrorsAreDistinctAndRetryLoadsRealList() {
        try (var scenario = launch("empty")) {
            onView(withId(R.id.inboxStatus)).check(matches(withText(R.string.inbox_empty)));
            onView(withId(R.id.inboxRetry)).check(matches(withEffectiveVisibility(Visibility.GONE)));
        }
        try (var scenario = launch("error")) {
            onView(withId(R.id.inboxStatus)).check(matches(withText(R.string.inbox_error)));
            onView(withId(R.id.inboxRetry)).perform(click());
            scenario.onActivity(a -> assertEquals(5, ((ListView) a.findViewById(R.id.inboxList)).getCount()));
        }
        try (var scenario = launch("unread")) {
            onView(withId(R.id.inboxSupport)).perform(click());
            scenario.onActivity(a -> assertEquals(ClientSupportActivity.class.getName(), a.target.getComponent().getClassName()));
        }
    }

    @Test public void lateResponseAfterLogoutCannotRestoreThePreviousAccount() {
        try (var scenario = launch("pending")) {
            scenario.onActivity(a -> a.mode = "logged-out");
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                a.pending.onSuccess(Collections.singletonList(new AppointmentNotice(
                        AppointmentInboxPreviewActivity.ID, AppointmentNotice.Kind.MATCHED, 2, 1, 0)));
                assertEquals(0, ((ListView) a.findViewById(R.id.inboxList)).getCount());
            });
            onView(withId(R.id.inboxStatus)).check(matches(withText(R.string.inbox_auth_error)));
        }
    }

    private void capture(String mode) throws Exception {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("captureInbox"))) return;
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        Bitmap image = instrumentation.getUiAutomation().takeScreenshot();
        File dest = new File(instrumentation.getTargetContext().getCacheDir(), "inbox-" + mode + ".png");
        try (FileOutputStream out = new FileOutputStream(dest)) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            image.recycle();
        }
    }
}
