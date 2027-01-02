package com.example.bodeul.data.coreapi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.CompanionSession;
import com.example.bodeul.domain.model.GuideStep;
import com.example.bodeul.domain.model.HospitalGuide;

import org.json.JSONArray;
import org.json.JSONObject;

import org.junit.Test;

public class CoreApiCompanionSessionClientTest {
    private static final String[] PRODUCT_CODES = {
            "MEETING_CONFIRMATION",
            "HOSPITAL_ROUTE",
            "RECEPTION_QUEUE",
            "VITALS_CHECK",
            "PRE_CONSULTATION",
            "CONSULTATION_SUPPORT",
            "CONSULTATION_SUMMARY",
            "PAYMENT_EVIDENCE",
            "PHARMACY_ROUTE",
            "PRESCRIPTION_DOCUMENTS",
            "MEDICATION_CONFIRMATION",
            "CARE_COMPLETION",
            "MANAGER_JOURNAL"
    };

    @Test
    public void stepNotesDoNotReuseLegacyTextOrPersistAfterScopeChange() throws Exception {
        var fixture = createSessionJson(2).put("fieldPhotoNote", "이전 현장 메모")
                .put("stepNotes", new JSONObject().put("values", new JSONObject()
                        .put("VITALS_CHECK", "측정 기록").put("PAYMENT_EVIDENCE", "수납 기록"))
                        .put("hospitalMinutes", 71).put("finalCondition", "NORMAL"));
        var first = CoreApiCompanionSessionClient.parseSessionSnapshot(fixture).merge(null, null);
        assertEquals("측정 기록", first.getStepNotes().get("VITALS_CHECK"));
        assertEquals("수납 기록", first.getStepNotes().get("PAYMENT_EVIDENCE"));
        assertEquals("이전 현장 메모", first.getFieldPhotoNote());
        assertEquals(Long.valueOf(71), first.getStepNotes().getHospitalMinutes());
        assertEquals("NORMAL", first.getStepNotes().getFinalCondition());
        fixture.remove("stepNotes");
        var revoked = CoreApiCompanionSessionClient.parseSessionSnapshot(fixture).merge(first, null);
        assertEquals("", revoked.getStepNotes().get("VITALS_CHECK"));
        assertEquals("", revoked.getCurrentStepNote());
        assertEquals("", revoked.getStepNotes().getFinalCondition());
    }

    @Test public void oldAndMalformedResponsesCannotConfirmStepWrites() throws Exception {
        String code = "RECEPTION_QUEUE";
        JSONObject row = createSessionJson(13).put("currentStepCode", code).put("currentStepOrder", 3);
        assertFalse(CoreApiCompanionSessionClient.parseSessionSnapshot(row).canSaveStepNote(code));
        row.put("stepNotes", new JSONObject().put("values", "잘못된 형식"));
        assertFalse(CoreApiCompanionSessionClient.parseSessionSnapshot(row).canSaveStepNote(code));
        JSONObject notes = new JSONObject();
        row.put("stepNotes", new JSONObject().put("values", notes));
        var start = CoreApiCompanionSessionClient.parseSessionSnapshot(row);
        assertTrue(start.canSaveStepNote(code));
        assertFalse(start.canSaveStepNote("VITALS_CHECK"));
        notes.put(code, "대기 10분");
        row.put("guardianUpdate", "대기 10분");
        assertFalse(start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row), code, "대기 10분", true));
        row.put("version", 4);
        assertTrue(start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row), code, " 대기 10분 ", true));
        for (String key : new String[]{"id", "managerUserId", "appointmentRequestId", "guardianUpdate",
                "currentStepCode"}) {
            Object original = row.get(key);
            row.put(key, "교체");
            assertFalse(key, start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row),
                    code, "대기 10분", true));
            row.put(key, original);
        }
        notes.put(code, "대기 11분");
        assertFalse(start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row), code, "대기 10분", true));
        notes.remove(code);
        assertTrue(start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row), code, "", false));
        row.remove("stepNotes");
        assertFalse(start.confirmsStepNote(CoreApiCompanionSessionClient.parseSessionSnapshot(row), code, "", false));
    }

    @Test
    public void formatInstantMillis_writesUtcIsoInstant() {
        assertEquals(
                "1970-01-01T00:00:01.234Z",
                CoreApiCompanionSessionClient.formatInstantMillis(1234L)
        );
    }

    @Test
    public void matchesExpectedStep_rejectsChangedStepBeforeVersionedRequest() {
        assertTrue(CoreApiCompanionSessionClient.matchesExpectedStep(
                " HOSPITAL_ROUTE ",
                "HOSPITAL_ROUTE"));
        assertFalse(CoreApiCompanionSessionClient.matchesExpectedStep(
                "HOSPITAL_ROUTE",
                "RECEPTION_QUEUE"));
    }

    @Test
    public void parseInstantMillis_acceptsUtcWithoutFraction() {
        assertEquals(
                1000L,
                CoreApiCompanionSessionClient.parseInstantMillis(
                        "1970-01-01T00:00:01Z")
        );
    }

    @Test
    public void parseInstantMillis_truncatesLongFractionToMillis() {
        assertEquals(
                1123L,
                CoreApiCompanionSessionClient.parseInstantMillis(
                        "1970-01-01T00:00:01.123456Z")
        );
    }

    @Test
    public void parseInstantMillis_acceptsIsoOffset() {
        assertEquals(
                1000L,
                CoreApiCompanionSessionClient.parseInstantMillis(
                        "1970-01-01T09:00:01+09:00")
        );
    }

    @Test
    public void parseInstantMillis_returnsZeroForMissingOrInvalidValue() {
        assertEquals(0L, CoreApiCompanionSessionClient.parseInstantMillis(null));
        assertEquals(0L, CoreApiCompanionSessionClient.parseInstantMillis(" "));
        assertEquals(
                0L,
                CoreApiCompanionSessionClient.parseInstantMillis("잘못된 시각")
        );
        assertEquals(
                0L,
                CoreApiCompanionSessionClient.parseInstantMillis(
                        "1970-01-01T00:00:01.Z")
        );
        assertEquals(
                0L,
                CoreApiCompanionSessionClient.parseInstantMillis(
                        "1970-01-01T00:00:01.123abcZ")
        );
    }

    @Test
    public void parseSessionSnapshot_preservesZeroOneSevenThirteenAndExtensionSteps()
            throws Exception {
        int[] counts = {0, 1, 7, 13, 14};
        for (int count : counts) {
            CoreApiCompanionSessionClient.SessionSnapshot snapshot =
                    CoreApiCompanionSessionClient.parseSessionSnapshot(
                            createSessionJson(count));

            HospitalGuide guide = snapshot.toHospitalGuide("서울대학교병원", "신경과");

            assertNotNull("steps 키가 있는 응답은 빈 배열도 snapshot으로 보존해야 합니다.", guide);
            assertEquals(count, guide.getSteps().size());
            assertEquals(count, snapshot.getGuideSteps().size());
            for (int index = 0; index < count; index++) {
                GuideStep step = guide.getSteps().get(index);
                String expectedCode = index < PRODUCT_CODES.length
                        ? PRODUCT_CODES[index]
                        : "UNLISTED_EXTENSION";
                String expectedTitle = index < PRODUCT_CODES.length
                        ? "단계 " + (index + 1)
                        : "병원별 추가 단계";
                String expectedDescription = index < PRODUCT_CODES.length
                        ? "설명 " + (index + 1)
                        : "추가 안내";

                assertEquals(index + 1, step.getOrder());
                assertEquals(expectedCode, step.getCode());
                assertEquals(expectedTitle, step.getTitle());
                assertEquals(expectedDescription, step.getDescription());
                assertEquals("", step.getVideoAssetId());
                assertEquals("", step.getVideoAssetVersion());
                assertEquals("", step.getVideoFallbackText());
            }
        }
    }

    @Test
    public void parseSessionSnapshot_preservesGuideVideoMetadataWithoutPlaybackUrl()
            throws Exception {
        JSONObject fixture = createSessionJson(2);
        fixture.getJSONArray("steps").getJSONObject(1)
                .put("videoAssetId", "hospital-route-main")
                .put("videoAssetVersion", "2026-09-01-r1")
                .put("videoFallbackText", "정문 안내 데스크를 지나 신경과 표지판을 따라가세요.");

        GuideStep routeStep = CoreApiCompanionSessionClient
                .parseSessionSnapshot(fixture)
                .toHospitalGuide("서울대학교병원", "신경과")
                .getSteps()
                .get(1);

        assertEquals("hospital-route-main", routeStep.getVideoAssetId());
        assertEquals("2026-09-01-r1", routeStep.getVideoAssetVersion());
        assertEquals(
                "정문 안내 데스크를 지나 신경과 표지판을 따라가세요.",
                routeStep.getVideoFallbackText());
        assertTrue(routeStep.hasVideoAssetMetadata());
        assertTrue(routeStep.hasCompleteVideoGuidanceMetadata());
    }

    @Test
    public void parseSessionSnapshot_preservesUnknownCodeAndServerDecision() throws Exception {
        JSONObject fixture = createSessionJson(14);
        fixture.put("currentStepOrder", 14);
        fixture.put("currentStepCode", "UNLISTED_EXTENSION");
        fixture.put("canAdvance", false);
        fixture.put("blockedReason", "LAST_STEP_REACHED");
        fixture.put("preConsultationConfirmed", true);

        CoreApiCompanionSessionClient.SessionSnapshot snapshot =
                CoreApiCompanionSessionClient.parseSessionSnapshot(fixture);
        HospitalGuide guide = snapshot.toHospitalGuide("서울대학교병원", "신경과");
        CompanionSession session = snapshot.merge(null, "legacy-appointment");

        assertNotNull(guide);
        GuideStep extension = guide.getSteps().get(13);
        assertEquals("UNLISTED_EXTENSION", extension.getCode());
        assertEquals("병원별 추가 단계", extension.getTitle());
        assertEquals("추가 안내", extension.getDescription());
        assertEquals("UNLISTED_EXTENSION", session.getCurrentStepCode());
        assertTrue(session.hasServerAdvanceDecision());
        assertFalse(session.isServerAdvanceAllowed());
        assertEquals("LAST_STEP_REACHED", session.getAdvanceBlockedReason());
        assertTrue(session.isPreConsultationConfirmed());
    }

    @Test
    public void parseSessionSnapshot_preservesLegacySevenStepTextAndNullableRevision()
            throws Exception {
        JSONObject fixture = createSessionJson(0);
        fixture.put("guideId", JSONObject.NULL);
        fixture.put("guideRevision", JSONObject.NULL);
        JSONArray steps = new JSONArray();
        String[] codes = {
                "LEGACY_CORE_PATIENT_CONTACT",
                "LEGACY_CORE_RECEPTION_PREPARATION",
                "LEGACY_CORE_RECEPTION",
                "LEGACY_CORE_CONSULTATION",
                "LEGACY_CORE_PAYMENT",
                "LEGACY_CORE_PHARMACY",
                "LEGACY_CORE_RETURN_AND_CLOSE"
        };
        for (int index = 0; index < codes.length; index++) {
            steps.put(new JSONObject()
                    .put("code", codes[index])
                    .put("order", index + 1)
                    .put("title", "원본 제목 " + (index + 1))
                    .put("description", "원본 설명 " + (index + 1)));
        }
        fixture.put("steps", steps);
        fixture.put("totalStepCount", 7);
        fixture.put("currentStepOrder", 3);
        fixture.put("currentStepCode", "LEGACY_CORE_RECEPTION");
        fixture.put("canAdvance", true);
        fixture.put("blockedReason", JSONObject.NULL);

        HospitalGuide guide = CoreApiCompanionSessionClient
                .parseSessionSnapshot(fixture)
                .toHospitalGuide("서울대학교병원", "신경과");

        assertNotNull(guide);
        assertNull(guide.getRevision());
        assertEquals("원본 제목 3", guide.getSteps().get(2).getTitle());
        assertEquals("원본 설명 3", guide.getSteps().get(2).getDescription());
    }

    @Test
    public void parseSessionSnapshot_usesLegacyFallbackOnlyWhenStepsKeyIsAbsent()
            throws Exception {
        JSONObject fixture = createSessionJson(7);
        fixture.remove("steps");
        fixture.remove("canAdvance");

        CoreApiCompanionSessionClient.SessionSnapshot snapshot =
                CoreApiCompanionSessionClient.parseSessionSnapshot(fixture);

        assertFalse(snapshot.hasGuideSnapshot());
        assertNull(snapshot.toHospitalGuide("서울대학교병원", "신경과"));
        assertFalse(snapshot.merge(null, "legacy-appointment").hasServerAdvanceDecision());
    }

    @Test
    public void managerDashboard_skipsRealtimeWhenCareBoundaryExistsInCompatibilityStatus()
            throws Exception {
        JSONObject fixture = createSessionJson(13)
                .put("currentStatus", "PAYMENT")
                .put("careEndedAt", "2026-08-29T02:00:00Z");

        CoreApiCompanionSessionClient.SessionSnapshot snapshot =
                CoreApiCompanionSessionClient.parseSessionSnapshot(fixture);

        assertTrue(snapshot.hasCareEnded());
        assertFalse(CoreApiManagerRepository.shouldEnrichDashboardWithRealtime(snapshot));
    }

    @Test
    public void managerDashboard_keepsRealtimeForActiveSession() throws Exception {
        JSONObject fixture = createSessionJson(12)
                .put("currentStatus", "PAYMENT")
                .put("careEndedAt", "");

        CoreApiCompanionSessionClient.SessionSnapshot snapshot =
                CoreApiCompanionSessionClient.parseSessionSnapshot(fixture);

        assertFalse(snapshot.hasCareEnded());
        assertTrue(CoreApiManagerRepository.shouldEnrichDashboardWithRealtime(snapshot));
    }

    @Test public void selectedGuideNeverFallsBackToTheFirstOrAReplacementSession() throws Exception {
        var recent = CoreApiCompanionSessionClient.parseSessionSnapshot(createSessionJson(13));
        var legacy = CoreApiCompanionSessionClient.parseSessionSnapshot(createSessionJson(7)
                .put("id", "second-session").put("currentStatus", "READY")
                .put("legacyFirestoreId", "legacy-seven").put("appointmentRequestId", "older"));
        var sessions = java.util.Arrays.asList(recent, legacy);
        assertEquals(recent, CoreApiManagerRepository.findActiveSession(sessions, null, null));
        assertEquals(legacy, CoreApiManagerRepository.findActiveSession(sessions, "older", null));
        assertEquals(legacy, CoreApiManagerRepository.findActiveSession(sessions, "older", "second-session"));
        assertNull(CoreApiManagerRepository.findActiveSession(sessions, "older", "replaced"));
        assertNull(CoreApiManagerRepository.findActiveSession(sessions, "missing", null));
        assertNull(CoreApiManagerRepository.findActiveSession(sessions, "", null));
        assertNull(CoreApiManagerRepository.findActiveSession(sessions, "legacy-seven", null));
    }

    @Test public void closedSessionOnlyOpensForOutstandingReport() throws Exception {
        var other = CoreApiCompanionSessionClient.parseSessionSnapshot(createSessionJson(13));
        for (String state : new String[]{"CANCELED", "COMPLETED"}) {
            for (String report : new String[]{"READY", "FAILED", "PENDING"}) {
                var row = CoreApiCompanionSessionClient.parseSessionSnapshot(createSessionJson(7)
                        .put("appointmentRequestId", "old").put("currentStatus", state)
                        .put("reportGenerationStatus", report));
                var found = CoreApiManagerRepository.findActiveSession(java.util.Arrays.asList(row, other), "old", null);
                if (state.equals("COMPLETED") && !report.equals("READY")) assertEquals(row, found);
                else assertNull(found);
            }
        }
    }

    private JSONObject createSessionJson(int stepCount) throws Exception {
        JSONArray steps = new JSONArray();
        for (int index = 0; index < stepCount; index++) {
            String code = index < PRODUCT_CODES.length
                    ? PRODUCT_CODES[index]
                    : "UNLISTED_EXTENSION";
            steps.put(new JSONObject()
                    .put("code", code)
                    .put("order", index + 1)
                    .put("title", index < PRODUCT_CODES.length
                            ? "단계 " + (index + 1)
                            : "병원별 추가 단계")
                    .put("description", index < PRODUCT_CODES.length
                            ? "설명 " + (index + 1)
                            : "추가 안내"));
        }

        return new JSONObject()
                .put("id", "ae9bcf19-58e4-4e61-8253-06913adbbeb9")
                .put("legacyFirestoreId", "legacy-session")
                .put("appointmentRequestId", "053c5d79-d5e8-4324-9907-a77ead090944")
                .put("managerUserId", "4b2e39de-12de-422c-b6a4-c57a805b1666")
                .put("currentStepOrder", 0)
                .put("totalStepCount", stepCount)
                .put("currentStatus", "MEETING")
                .put("guardianUpdate", "")
                .put("locationSummary", "")
                .put("fieldPhotoNote", "")
                .put("medicationNote", "")
                .put("pharmacySummary", "")
                .put("preConsultationConfirmed", false)
                .put("prescriptionCollected", false)
                .put("pharmacyCompleted", false)
                .put("medicationGuidanceCompleted", false)
                .put("liveLocationSharingActive", false)
                .put("liveLocationSharingStartedAt", "")
                .put("locationAlertStage", "none")
                .put("locationAlertSentAt", "")
                .put("version", 3)
                .put("guideId", "45bd0403-59a7-449a-90f6-fae10c79da30")
                .put("guideRevision", 4)
                .put("steps", steps)
                .put("currentStepCode", JSONObject.NULL)
                .put("canAdvance", stepCount > 0)
                .put("blockedReason", stepCount > 0 ? JSONObject.NULL : "GUIDE_NOT_READY");
    }
}
