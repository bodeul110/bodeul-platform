package com.example.bodeul.debug;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static org.hamcrest.Matchers.anything;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.content.Context;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.espresso.action.GeneralClickAction;
import androidx.test.espresso.action.Press;
import androidx.test.espresso.action.Tap;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingHospitalOption;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingMeetingLocationSelection;
import com.example.bodeul.ui.booking.BookingHospitalSelectorActivity;
import com.example.bodeul.ui.booking.BookingLocationSelectorActivity;
import com.example.bodeul.ui.booking.BookingMeetingManualSheet;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/** 명시적으로 선택할 때만 개발 서버를 조회한다. 계정 전환, 기기 위치 사용, 예약 저장은 하지 않는다. */
public final class PreviewPlaceFlowTest {
    private static final String HOSPITAL = "서울대학교병원";
    private static final String MEETING = "혜화역";

    private Context verifiedPreview() {
        assumeTrue("bodeul-dev".equals(InstrumentationRegistry.getArguments().getString("livePlaces")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(BuildConfig.DEBUG && BuildConfig.INTEGRATED_PREVIEW);
        assertEquals("bodeul-dev", FirebaseApp.getInstance().getOptions().getProjectId());
        assertEquals("https://bodeul-core-api-preview-cyvvxy3kia-an.a.run.app",
                context.getString(R.string.bodeul_core_api_base_url).replaceAll("/+$", ""));
        assertNotNull("개발 계정 로그인이 필요합니다.", FirebaseAuth.getInstance().getCurrentUser());

        return context;
    }

    @Test public void hospitalCoordinatesDriveStationAndMeetingSelection() {
        Context context = verifiedPreview();
        BookingHospitalSelection hospital = chooseHospital(context, false);
        assertEquals(HOSPITAL, hospital.getHospitalName());
        assertEquals("내과", hospital.getDepartmentName());
        assertEquals(37.58, hospital.getHospitalLatitude(), 0.01);
        assertEquals(127.00, hospital.getHospitalLongitude(), 0.01);
        try (var screen = BookingResultScenario.open(BookingLocationSelectorActivity.class,
                BookingLocationSelectorActivity.createIntent(context, hospital,
                        new BookingMeetingLocationSelection("", "")))) {
            await(screen, a -> {
                ViewGroup rows = a.findViewById(R.id.visitPlaceRows);
                return rows != null && rows.getChildCount() > 0;
            }, "병원 주변 역을 불러오지 못했습니다.");
            WindowSettled.await();
            onView(withId(R.id.buttonBookingLocationManual)).perform(click());
            WindowSettled.await();
            onView(withId(R.id.inputBookingMeetingManual)).inRoot(isDialog())
                    .perform(replaceText(MEETING), closeSoftKeyboard());
            onView(withId(R.id.visitSearchButton)).inRoot(isDialog()).perform(click());
            View[] candidate = new View[1];
            await(screen, a -> {
                for (var fragment : a.getSupportFragmentManager().getFragments()) {
                    if (!(fragment instanceof BookingMeetingManualSheet) || fragment.getView() == null) continue;
                    ViewGroup rows = fragment.getView().findViewById(R.id.visitPlaceRows);
                    for (int i = 0; i < rows.getChildCount(); i++) {
                        TextView name = rows.getChildAt(i).findViewById(R.id.visitPlaceName);
                        if (name.getText().toString().startsWith(MEETING)) {
                            candidate[0] = name;
                            return true;
                        }
                    }
                }
                return false;
            }, "만남 장소 검색 결과가 없습니다.");
            onView(is(candidate[0])).inRoot(isDialog()).perform(scrollTo(), click());
            WindowSettled.await();
            onView(withId(R.id.buttonBookingLocationConfirm)).perform(click());
            var result = screen.getResult();
            assertEquals(Activity.RESULT_OK, result.getResultCode());
            assertTrue(BookingLocationSelectorActivity.parseResult(result.getResultData())
                    .getMeetingPlace().startsWith(MEETING));
        }
    }

    @Test public void mapConfirmsDepartmentAndOnlyExactStationExitIsSelectable() {
        Context context = verifiedPreview();
        BookingHospitalSelection hospital = chooseHospital(context, true);
        try (var recent = BookingResultScenario.open(BookingHospitalSelectorActivity.class,
                BookingHospitalSelectorActivity.createIntent(context, new BookingHospitalSelection("", "")))) {
            await(recent, a -> {
                ListView list = a.findViewById(R.id.listBookingHospitalOptions);
                if (!a.findViewById(R.id.hospitalRecentHeader).isShown() || list.getChildCount() == 0) return false;
                var first = (BookingHospitalOption) list.getItemAtPosition(0);
                return HOSPITAL.equals(first.getHospitalName()) && !first.getAddress().isEmpty()
                        && first.getLatitude() == hospital.getHospitalLatitude()
                        && first.getLongitude() == hospital.getHospitalLongitude()
                        && !a.findViewById(R.id.buttonClearBookingHospital).isShown()
                        && !list.getChildAt(0).findViewById(R.id.buttonBookingHospitalMap).isShown()
                        && a.findViewById(R.id.hospitalShowMap).isShown();
            }, "방금 선택한 병원의 주소·지도 또는 최근 목록이 복원되지 않았습니다.");
        }
        assertEquals(HOSPITAL, hospital.getHospitalName());
        assertEquals("내과", hospital.getDepartmentName());
        try (var screen = BookingResultScenario.open(BookingLocationSelectorActivity.class,
                BookingLocationSelectorActivity.createIntent(context, hospital,
                        new BookingMeetingLocationSelection("", "")))) {
            View[] target = new View[1];
            await(screen, a -> {
                ViewGroup rows = a.findViewById(R.id.visitPlaceRows);
                for (int i = 0; i < rows.getChildCount(); i++) {
                    TextView station = rows.getChildAt(i).findViewById(R.id.visitPlaceName);
                    if (!station.getText().toString().startsWith(MEETING)) continue;
                    target[0] = rows.getChildAt(i).findViewById(R.id.visitStationExits);
                    return target[0].isShown();
                }
                return false;
            }, "혜화역 출구 보기 버튼이 없습니다.");
            WindowSettled.await();
            onView(is(target[0])).perform(scrollTo(), click());
            await(screen, a -> {
                ViewGroup rows = a.findViewById(R.id.visitPlaceRows);
                if (rows.getChildCount() == 0 || !a.findViewById(R.id.visitExitActions).isShown()) return false;
                for (int i = 0; i < rows.getChildCount(); i++) {
                    TextView name = rows.getChildAt(i).findViewById(R.id.visitPlaceName);
                    assertTrue(name.getText().toString().matches("혜화역.*[1-4]번출구"));
                }
                target[0] = rows.getChildAt(0).findViewById(R.id.visitPlacePick);
                return true;
            }, "실제 역 출구를 찾지 못했습니다.");
            WindowSettled.await();
            onView(is(target[0])).perform(scrollTo(), click());
            WindowSettled.await();
            onView(withId(R.id.buttonBookingLocationConfirm)).perform(click());
            var result = screen.getResult();
            assertEquals(Activity.RESULT_OK, result.getResultCode());
            assertTrue(BookingLocationSelectorActivity.parseResult(result.getResultData())
                    .getMeetingPlace().contains("번출구"));
        }
    }

    private BookingHospitalSelection chooseHospital(Context context, boolean map) {
        try (var screen = BookingResultScenario.open(BookingHospitalSelectorActivity.class,
                BookingHospitalSelectorActivity.createIntent(context, new BookingHospitalSelection("", "")))) {
            WindowSettled.await();
            onView(withId(R.id.searchBookingHospital)).perform(replaceText(HOSPITAL), closeSoftKeyboard());
            int[] position = {-1};
            await(screen, a -> {
                ListView list = a.findViewById(R.id.listBookingHospitalOptions);
                if (!list.isShown() || a.findViewById(R.id.bookingHospitalPartialResults).isShown()) return false;
                for (int i = 0; i < list.getCount(); i++) {
                    BookingHospitalOption option = (BookingHospitalOption) list.getItemAtPosition(i);
                    if (HOSPITAL.equals(option.getHospitalName()) && option.getLatitude() > 0) {
                        position[0] = i;
                        return true;
                    }
                }
                return false;
            }, "외부 검색으로 병원 좌표를 받지 못했습니다.");
            onData(anything()).inAdapterView(withId(R.id.listBookingHospitalOptions))
                    .atPosition(position[0]).onChildView(withId(map
                            ? R.id.buttonBookingHospitalMap : R.id.buttonBookingHospitalOption)).perform(click());
            if (map) {
                WindowSettled.await();
                onView(withId(R.id.hospitalMapAddress)).inRoot(isDialog())
                        .check((view, error) -> assertTrue(view.isShown() && ((TextView) view).length() > 0));
                View[] status = new View[1];
                onView(withId(R.id.hospitalMapStatus)).inRoot(isDialog())
                        .check((view, error) -> status[0] = view);
                await(screen, a -> !status[0].isShown(), "지도 SDK가 준비되지 않았습니다.");
                View[] card = new View[1];
                onView(withId(R.id.hospitalSelectedCard)).inRoot(isDialog())
                        .check((view, error) -> card[0] = view);
                WindowSettled.await();
                onView(withId(R.id.hospitalMapSurface)).inRoot(isDialog()).perform(mapTap(false));
                await(screen, a -> !card[0].isShown(), "지도 바탕을 눌러도 선택이 해제되지 않았습니다.");
                onView(withId(R.id.hospitalMapSurface)).inRoot(isDialog()).perform(mapTap(true));
                await(screen, a -> card[0].isShown()
                        && HOSPITAL.contentEquals(((TextView)card[0].findViewById(R.id.hospitalMapName)).getText()),
                        "지도의 병원 핀을 눌러도 같은 병원 카드가 열리지 않았습니다.");
                onView(withId(R.id.hospitalMapChoose)).inRoot(isDialog()).perform(click());
            }
            WindowSettled.await();
            onView(withTagValue(is((Object) "내과"))).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.buttonConfirmBookingDepartment)).inRoot(isDialog()).perform(click());
            var result = screen.getResult();
            assertEquals(Activity.RESULT_OK, result.getResultCode());
            return BookingHospitalSelectorActivity.parseResult(result.getResultData());
        }
    }

    // 선택한 병원은 지도의 중앙에 있다. 지도의 표시 영역에 맞춰 핀 머리와 빈 곳을 실제로 누른다.
    private static GeneralClickAction mapTap(boolean pin) {
        return new GeneralClickAction(Tap.SINGLE, view -> {
            int[] at = new int[2];
            view.getLocationOnScreen(at);
            float up = view.getResources().getDisplayMetrics().density * 16;
            return new float[]{at[0] + view.getWidth() * (pin ? 0.5f : 0.2f),
                    at[1] + (pin ? view.getHeight() * 0.5f - up : view.getHeight() * 0.2f)};
        }, Press.FINGER);
    }

    private static <A extends Activity> void await(BookingResultScenario<A> screen, Predicate<A> ready, String error) {
        AtomicBoolean done = new AtomicBoolean();
        long deadline = SystemClock.uptimeMillis() + 45_000;
        while (SystemClock.uptimeMillis() < deadline) {
            screen.onActivity(a -> done.set(ready.test(a)));
            if (done.get()) return;
            SystemClock.sleep(100);
        }
        fail(error);
    }
}
