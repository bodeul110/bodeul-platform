package com.example.bodeul.ui.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.HospitalGuide;
import com.example.bodeul.domain.model.ManagerDashboard;
import com.example.bodeul.domain.model.SessionStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Clip;
import com.example.bodeul.data.guide.HospitalRouteVideoSource.Segment;

import org.junit.Test;

import java.util.Collections;

public class ManagerGuideVideoGuidancePolicyTest {
    private ManagerDashboard dashboard(GuideStep step, String hospital, String department,
                                       String managerId, AppointmentStatus status) {
        AppointmentRequest request = new AppointmentRequest("r", "p", "", hospital, department,
                "", "본관", "", status, managerId);
        CompanionSession session = new CompanionSession("s", "r", "manager", 2, SessionStatus.MEETING,
                "", "", "", "", "", false);
        session.setCurrentStepCode(step.getCode());
        HospitalGuide guide = new HospitalGuide("g", "서울대학교 병원", "신경과",
                Collections.singletonList(step));
        return new ManagerDashboard(new User("manager", UserRole.MANAGER, "매니저", "", ""),
                null, null, request, session, guide, null);
    }

    @Test public void routeRequiresMatchingActiveAssignmentAndDepartment() {
        GuideStep route = new GuideStep("HOSPITAL_ROUTE", 2, "", "");
        ManagerDashboard active = dashboard(route, "서울대병원 본관", "신경과", "manager",
                AppointmentStatus.IN_PROGRESS);
        assertTrue(ManagerGuideVideoGuidancePolicy.canReview(active, route));
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, null));
        for (String other : new String[]{"분당서울대학교병원", "서울대학교병원 어린이병원", "", null}) {
            assertFalse(ManagerGuideVideoGuidancePolicy.canReview(
                    dashboard(route, other, "신경과", "manager", AppointmentStatus.MATCHED), route));
        }
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(
                dashboard(route, "서울대병원", "신경외과", "manager", AppointmentStatus.MATCHED), route));
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(
                dashboard(route, "서울대병원", "신경과", "other", AppointmentStatus.MATCHED), route));
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(
                dashboard(route, "서울대병원", "신경과", "manager", AppointmentStatus.CANCELED), route));
        active.getSession().setStatus(SessionStatus.COMPLETED);
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, route));
    }

    @Test public void resumeRequiresTheSameGuideStepAndClipVersionAndCareMustStillBeActive() {
        GuideStep step = new GuideStep("HOSPITAL_ROUTE", 2, "", "");
        var active = dashboard(step, "서울대병원", "신경과", "manager", AppointmentStatus.IN_PROGRESS);
        var file = new java.io.File("clinic.mp4");
        var clips = Collections.singletonList(new Clip(Segment.CLINIC, file, 100, 42, 5));
        var changed = Collections.singletonList(new Clip(Segment.CLINIC, file, 100, 42, 6));
        var key = ManagerGuideVideoGuidancePolicy.resumeKey(active, step, clips);
        org.junit.Assert.assertArrayEquals(key, ManagerGuideVideoGuidancePolicy.resumeKey(active, step, clips));
        assertFalse(java.util.Arrays.equals(key, ManagerGuideVideoGuidancePolicy.resumeKey(active, step, changed)));
        assertFalse(java.util.Arrays.equals(key, ManagerGuideVideoGuidancePolicy.resumeKey(
                active, new GuideStep("HOSPITAL_ROUTE", 3, "", ""), clips)));
        active.getSession().applyCompletionState(123, "", "", 0, "", 0, Collections.emptyList());
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, step));
    }

    @Test public void legacyRouteIsScopedToTheExactStep() {
        GuideStep step = new GuideStep("LEGACY_CORE_RECEPTION_PREPARATION", 2, "", "");
        ManagerDashboard active = dashboard(step, "서울대학교병원", "신경과", "manager",
                AppointmentStatus.MATCHED);
        active.getSession().setStatus(SessionStatus.WAITING);
        assertTrue(ManagerGuideVideoGuidancePolicy.canReview(active, step));
        active.getSession().setCurrentStepOrder(3);
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, step));
        active.getSession().setCurrentStepOrder(2);
        active.getSession().setCurrentStepCode("RECEPTION_QUEUE");
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, step));
        assertFalse(ManagerGuideVideoGuidancePolicy.canReview(active, new GuideStep("RECEPTION_QUEUE", 2, "", "")));
    }

    @Test
    public void resolve_hidesVideoGuidanceOutsideHospitalRoute() {
        ManagerGuideVideoGuidancePolicy.Result result =
                ManagerGuideVideoGuidancePolicy.resolve(new GuideStep(
                        "MEETING_CONFIRMATION",
                        1,
                        "상봉 확인",
                        "환자와 만납니다.",
                        "unexpected-asset",
                        "v1",
                        "대체 안내"));

        assertEquals(ManagerGuideVideoGuidancePolicy.State.HIDDEN, result.getState());
        assertFalse(result.isVisible());
    }

    @Test
    public void resolve_usesFallbackOnlyWhenAssetMetadataIsMissingOrPartial() {
        ManagerGuideVideoGuidancePolicy.Result missing =
                ManagerGuideVideoGuidancePolicy.resolve(new GuideStep(
                        "HOSPITAL_ROUTE",
                        2,
                        "병원 이동",
                        "기본 단계 설명",
                        "",
                        "",
                        "안내 데스크를 지나 신경과 표지판을 따라가세요."));
        ManagerGuideVideoGuidancePolicy.Result partial =
                ManagerGuideVideoGuidancePolicy.resolve(new GuideStep(
                        "HOSPITAL_ROUTE",
                        2,
                        "병원 이동",
                        "기본 단계 설명",
                        "route-asset",
                        "",
                        ""));
        ManagerGuideVideoGuidancePolicy.Result missingFallback =
                ManagerGuideVideoGuidancePolicy.resolve(new GuideStep(
                        "HOSPITAL_ROUTE",
                        2,
                        "병원 이동",
                        "기본 단계 설명",
                        "route-asset",
                        "v1",
                        ""));

        assertEquals(ManagerGuideVideoGuidancePolicy.State.FALLBACK_ONLY, missing.getState());
        assertEquals(
                "안내 데스크를 지나 신경과 표지판을 따라가세요.",
                missing.getFallbackText());
        assertEquals(ManagerGuideVideoGuidancePolicy.State.FALLBACK_ONLY, partial.getState());
        assertEquals("", partial.getFallbackText());
        assertEquals(
                ManagerGuideVideoGuidancePolicy.State.FALLBACK_ONLY,
                missingFallback.getState());
    }

    @Test
    public void resolve_marksCompleteAssetMetadataWithoutExposingIdentifier() {
        ManagerGuideVideoGuidancePolicy.Result result =
                ManagerGuideVideoGuidancePolicy.resolve(new GuideStep(
                        "HOSPITAL_ROUTE",
                        2,
                        "병원 이동",
                        "기본 단계 설명",
                        "route-asset",
                        "v2",
                        "텍스트 대체 안내"));

        assertEquals(ManagerGuideVideoGuidancePolicy.State.ASSET_REGISTERED, result.getState());
        assertTrue(result.isVisible());
        assertTrue(result.hasRegisteredAsset());
        assertEquals("텍스트 대체 안내", result.getFallbackText());
    }

    @Test
    public void confirmation_requiresRouteStepAdvance() {
        assertTrue(ManagerGuideAdvanceConfirmationPolicy.requiresConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                " HOSPITAL_ROUTE "));
        assertTrue(ManagerGuideAdvanceConfirmationPolicy.requiresConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "PHARMACY_ROUTE"));
        assertTrue(ManagerGuideAdvanceConfirmationPolicy.requiresConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "LEGACY_CORE_RECEPTION_PREPARATION"));
        assertFalse(ManagerGuideAdvanceConfirmationPolicy.requiresConfirmation(
                ManagerGuidePrimaryAction.NONE,
                "HOSPITAL_ROUTE"));
        assertFalse(ManagerGuideAdvanceConfirmationPolicy.requiresConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "RECEPTION_QUEUE"));
    }

    @Test
    public void confirmation_appliesOnlyToSameSessionAndStep() {
        assertFalse(ManagerGuideAdvanceConfirmationPolicy.canApplyConfirmation(
                ManagerGuidePrimaryAction.ADVANCE, " ", "HOSPITAL_ROUTE", null, "HOSPITAL_ROUTE"));
        assertTrue(ManagerGuideAdvanceConfirmationPolicy.canApplyConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "session-1",
                "HOSPITAL_ROUTE",
                "session-1",
                " HOSPITAL_ROUTE "));
        assertTrue(ManagerGuideAdvanceConfirmationPolicy.canApplyConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "session-1",
                "LEGACY_CORE_RECEPTION_PREPARATION",
                "session-1",
                "LEGACY_CORE_RECEPTION_PREPARATION"));
        assertFalse(ManagerGuideAdvanceConfirmationPolicy.canApplyConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "session-1",
                "HOSPITAL_ROUTE",
                "session-2",
                "HOSPITAL_ROUTE"));
        assertFalse(ManagerGuideAdvanceConfirmationPolicy.canApplyConfirmation(
                ManagerGuidePrimaryAction.ADVANCE,
                "session-1",
                "HOSPITAL_ROUTE",
                "session-1",
                "RECEPTION_QUEUE"));
    }
}
