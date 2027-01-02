package com.example.bodeul.debug;

import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static org.hamcrest.Matchers.not;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import com.example.bodeul.data.ManagerSignupDrafts;
import android.graphics.Rect;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.core.graphics.ColorUtils;
import androidx.core.content.FileProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.bodeul.R;
import com.example.bodeul.data.*;
import com.example.bodeul.domain.model.*;
import com.example.bodeul.ui.manager.*;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;

/** 실제 등록·관리 화면의 파일 계약과 화면 재생성을 합성 저장소로 검증한다. */
@RunWith(AndroidJUnit4.class)
public class ManagerDocumentsFigmaTest {
    private boolean publishBadge;
    private final EnumMap<QualificationSamples.Kind, QualificationReview> reviews =
            new EnumMap<>(QualificationSamples.Kind.class);
    private User user;
    private ManagerHomeProfile profile;
    private boolean failRead, delayRead, failDraft;
    private boolean reviewEnabled = true;
    private int uploads, drafts, submissions, previews, reads;
    private ManagerDocumentFileType uploadedType;
    private Uri uploadedUri;
    private File sample;
    private RepositoryCallback<ManagerDocumentFileMetadata> upload;
    private RepositoryCallback<ManagerHomeProfile> submit;
    private final List<RepositoryCallback<ManagerDocumentOverview>> pendingReads = new ArrayList<>();

    @Before @SuppressWarnings("unchecked") public void setup() {
        user = new User("owner", UserRole.MANAGER, "검증 매니저", "test@example.test", "01000000000");
        profile = profile(ManagerDocumentStatus.NOT_SUBMITTED);
        ManagerDocumentsFigmaPreviewActivity.pickerCount = 0;
        ManagerDocumentsFigmaPreviewActivity.cameraOutput = null;
        ManagerDocumentsFigmaPreviewActivity.openedPreviews = 0;
        ManagerDocumentsFigmaPreviewActivity.pickerMimeTypes = null;
        ManagerDocumentsFigmaPreviewActivity.lastNavigation = null;
        ManagerDocumentsFigmaPreviewActivity.auth = (AuthRepository) Proxy.newProxyInstance(AuthRepository.class.getClassLoader(), new Class[]{AuthRepository.class}, (p,m,a) -> {
            if (m.getName().equals("getCurrentUser")) ((RepositoryCallback<User>) a[0]).onSuccess(user);
            else throw new AssertionError("인증 변경 금지: " + m.getName());
            return null;
        });
        ManagerDocumentsFigmaPreviewActivity.repository = (ManagerRepository) Proxy.newProxyInstance(ManagerRepository.class.getClassLoader(), new Class[]{ManagerRepository.class}, (p,m,a) -> {
            switch (m.getName()) {
                case "isFirebaseBacked": return false;
                case "isManagerProfileEnabled": return reviewEnabled;
                case "getQualificationReviews":
                    assertTrue(reviewEnabled);
                    assertEquals(user.getId(), a[0]);
                    ((RepositoryCallback<List<QualificationReview>>) a[1]).onSuccess(new ArrayList<>(reviews.values()));
                    return null;
                case "submitQualificationReview":
                    assertEquals(user.getId(), a[0]);
                    QualificationSamples.Kind kind = (QualificationSamples.Kind) a[1];
                    long version = (long) a[2];
                    assertEquals(reviews.containsKey(kind) ? reviews.get(kind).version() : 0L, version);
                    reviews.put(kind, new QualificationReview(kind, a[3] == null
                            ? QualificationReview.Status.REMOVED : QualificationReview.Status.PENDING,
                            version + 1, (Bitmap) a[3], "2026-12-31T00:00:00Z"));
                    publishBadge = (boolean) a[4];
                    ((RepositoryCallback<List<QualificationReview>>) a[5]).onSuccess(new ArrayList<>(reviews.values()));
                    return null;
                case "getManagerDocumentOverview":
                    reads++;
                    RepositoryCallback<ManagerDocumentOverview> callback = (RepositoryCallback<ManagerDocumentOverview>) a[1];
                    if (delayRead) pendingReads.add(callback);
                    else if (failRead) callback.onError("테스트 조회 실패");
                    else callback.onSuccess(new ManagerDocumentOverview(user, profile));
                    return null;
                case "saveManagerDocumentDraftFileMetadata":
                    drafts++;
                    RepositoryCallback<ManagerHomeProfile> draft = (RepositoryCallback<ManagerHomeProfile>) a[2];
                    if (failDraft) draft.onError("테스트 초안 저장 실패");
                    else {
                        profile = profile(ManagerDocumentStatus.NOT_SUBMITTED, (ManagerDocumentFileMetadata) a[1]);
                        draft.onSuccess(profile);
                    }
                    return null;
                case "saveManagerDocumentSummary":
                    submissions++; submit = (RepositoryCallback<ManagerHomeProfile>) a[2]; return null;
                default: throw new AssertionError("허용하지 않은 서류 호출: " + m.getName());
            }
        });
        ManagerDocumentsFigmaPreviewActivity.uploader = new ManagerDocumentStorageUploader() {
            @Override public boolean isFirebaseBacked() { return false; }
            @Override public void uploadDocument(String id, ManagerDocumentFileType type, Uri uri, RepositoryCallback<ManagerDocumentFileMetadata> callback) {
                assertEquals("owner", id); uploads++; uploadedType = type; uploadedUri = uri; upload = callback;
            }
        };
        ManagerDocumentsFigmaPreviewActivity.resolver = (metadata, callback) -> {
            previews++; callback.onSuccess(Uri.parse("content://test/preview.png"));
        };
    }
    @After public void cleanup() {
        if (sample != null) assertTrue(sample.delete());
        ManagerDocumentsFigmaPreviewActivity.cameraOutput = null;
        ManagerDocumentsFigmaPreviewActivity.auth = null;
        ManagerDocumentsFigmaPreviewActivity.repository = null;
        ManagerDocumentsFigmaPreviewActivity.uploader = null;
        ManagerDocumentsFigmaPreviewActivity.resolver = null;
    }

    @Test public void signupProofNeedsSameAccountAndSaveBeforeAnyUpload() throws Exception {
        Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        String uid = user.getId();
        Bitmap proof = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888);
        proof.eraseColor(android.graphics.Color.BLUE);
        var kind = ManagerSignupDrafts.Kind.PROOF;
        assertTrue(ManagerSignupDrafts.save(context(), uid, proof, proof));
        try (var scenario = launch(false)) {
            assertFalse(ManagerSignupDrafts.available(context(), uid + "-other", kind));
            assertEquals(768, ManagerSignupDrafts.read(context(), uid, kind).getWidth());
            chooseSource(false, R.id.signupDraftProof);
            waitForRead(scenario);
            awaitSheet();
            onView(withText(R.string.signup_proof_reuse_hint)).inRoot(isDialog()).perform(scrollTo());
            assertEquals(0, uploads);
            onView(withId(R.id.qualificationPreviewClose)).inRoot(isDialog()).perform(scrollTo(), click());
            assertEquals(0, uploads);
            assertTrue(ManagerSignupDrafts.available(context(), uid, kind));
            chooseSource(false, R.id.signupDraftProof);
            waitForRead(scenario);
            savePreview();
            assertEquals(1, uploads);
            assertEquals(ManagerDocumentFileType.LICENSE, uploadedType);
            byte[] sample = readImage(uploadedUri);
            var uploaded = android.graphics.BitmapFactory.decodeByteArray(sample, 0, sample.length);
            assertEquals(768, uploaded.getWidth());
            assertEquals(android.graphics.Color.BLUE, uploaded.getPixel(20, 20));
            scenario.onActivity(a -> upload.onSuccess(file(ManagerDocumentFileType.LICENSE)));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(isEnabled()));
            long deadline = android.os.SystemClock.elapsedRealtime() + 4000;
            while (ManagerSignupDrafts.available(context(), uid, kind)
                    && android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(40);
            assertFalse(ManagerSignupDrafts.available(context(), uid, kind));
            assertTrue(ManagerSignupDrafts.available(context(), uid, ManagerSignupDrafts.Kind.PORTRAIT));
            assertEquals(0, submissions);
        } finally {
            for (var item : ManagerSignupDrafts.Kind.values()) ManagerSignupDrafts.remove(context(), uid, item);
        }
    }

    @Test public void registrationShowsOnlySupportedQualificationAndDisabledSubmit() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            geometry(scenario); capture("registration");
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            onView(withId(R.id.buttonManagerDocumentPrimaryUpload)).perform(scrollTo(), click());
            onView(withText(R.string.manager_document_registration_document_nursing_license)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withText(R.string.manager_document_registration_document_elderly_care_license)).inRoot(isDialog()).check(matches(isDisplayed()));
            androidx.test.espresso.Espresso.pressBack();
            assertEquals(0, uploads); assertEquals(0, submissions);
        }
    }
    @Test public void noticeRequiresConfirmationForNewAndReplacementFiles() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            onView(withId(R.id.buttonManagerDocumentPrimaryUpload)).perform(scrollTo(), click());
            onView(withText(R.string.manager_document_registration_document_nursing_license)).inRoot(isDialog()).perform(click());
            onView(withText(R.string.qualification_notice_scope)).inRoot(isDialog()).perform(scrollTo());
            awaitSheet();
            capture("notice");
            onView(withId(R.id.qualificationNoticeClose)).inRoot(isDialog()).perform(click());
            assertEquals(0, ManagerDocumentsFigmaPreviewActivity.pickerCount);
            scenario.onActivity(a -> a.onDocumentUploadRequested(ManagerDocumentFileType.LICENSE));
            onView(withText(R.string.qualification_notice_mask)).inRoot(isDialog()).perform(scrollTo());
            scenario.recreate();
            assertEquals(0, ManagerDocumentsFigmaPreviewActivity.pickerCount);
            assertEquals(0, uploads);
        }
    }

    @Test public void optionalReviewRequiresSeparateConsentAndUsesServerVersion() throws Exception {
        Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        String uid = "test-" + UUID.randomUUID();
        user = new User(uid, UserRole.MANAGER, "검수", "test@example.test", "01000000000");
        Bitmap sample = Bitmap.createBitmap(128, 128, Bitmap.Config.RGB_565);
        sample.eraseColor(android.graphics.Color.BLUE);
        var kind = QualificationSamples.Kind.CARE;
        var store = QualificationSamples.forOwner(uid);
        store.set(context(), kind, sample);
        try (var scenario = launch(true)) {
            awaitOptional(scenario, R.id.optionalCare, true);
            assertTrue(reviews.isEmpty());
            var submitButton = org.hamcrest.Matchers.allOf(withId(R.id.optionalReviewSend),
                    isDescendantOfA(withId(R.id.optionalCare)));
            onView(submitButton).perform(scrollTo(), click());
            awaitSheet();
            onView(withId(R.id.qualificationPublish)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.qualificationPreviewClose)).inRoot(isDialog()).perform(scrollTo(), click());
            assertTrue(reviews.isEmpty());
            onView(submitButton).perform(scrollTo(), click());
            awaitSheet();
            onView(withId(R.id.qualificationPublish)).inRoot(isDialog()).check(matches(isNotChecked()));
            savePreview();
            assertFalse(publishBadge);
            assertEquals(QualificationReview.Status.PENDING, reviews.get(kind).status());
            onView(withSubstring(context().getString(R.string.optional_review_pending))).check(matches(isDisplayed()));
            scenario.moveToState(Lifecycle.State.CREATED);
            reviews.put(kind, new QualificationReview(kind, QualificationReview.Status.REJECTED,
                    2, sample, "2026-12-31T00:01:00Z"));
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withSubstring(context().getString(R.string.optional_review_rejected))).perform(scrollTo());
            clickReviewAction(scenario, R.id.optionalReviewSend);
            awaitSheet();
            onView(withId(R.id.qualificationPublish)).inRoot(isDialog()).perform(scrollTo(), click());
            savePreview();
            assertTrue(publishBadge);
            assertEquals(3, reviews.get(kind).version());
            scenario.moveToState(Lifecycle.State.CREATED);
            reviews.put(kind, new QualificationReview(kind, QualificationReview.Status.APPROVED,
                    4, sample, "2026-12-31T00:03:00Z"));
            scenario.moveToState(Lifecycle.State.RESUMED);
            onView(withSubstring(context().getString(R.string.optional_review_approved))).perform(scrollTo());
            clickReviewAction(scenario, R.id.optionalReviewView);
            awaitSheet();
            onView(withId(R.id.qualificationReviewWithdraw)).inRoot(isDialog()).perform(scrollTo(), click());
            assertEquals(QualificationReview.Status.APPROVED, reviews.get(kind).status());
            onView(withId(R.id.finalActionAccept)).inRoot(isDialog()).perform(scrollTo(), click());
            assertFalse(publishBadge);
            assertEquals(QualificationReview.Status.REMOVED, reviews.get(kind).status());
            assertEquals(5, reviews.get(kind).version());
            assertNull(reviews.get(kind).image());
            assertNotNull(store.get(kind));
            assertEquals(0, submissions);
        } finally {
            store.set(context(), kind, null);
            QualificationSamples.clear();
        }
    }

    private static void clickReviewAction(ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario, int button) {
        var control = onView(org.hamcrest.Matchers.allOf(withId(button), isDescendantOfA(withId(R.id.optionalCare))));
        control.perform(scrollTo()).check(matches(isDisplayed())).check(matches(isEnabled()));
        scenario.onActivity(a -> {
            View target = a.findViewById(R.id.optionalCare).findViewById(button);
            assertTrue(target.performClick());
        });
        awaitSheet();
    }

    @Test public void signupOptionalSampleIsScopedAndNeedsLocalConfirmation() throws Exception {
        Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        reviewEnabled = false;
        String uid = "test-" + UUID.randomUUID();
        user = new User(uid, UserRole.MANAGER, "검수", "test@example.test", "01000000000");
        var original = Bitmap.createBitmap(600, 320, Bitmap.Config.ARGB_8888);
        var care = QualificationSamples.Kind.CARE;
        var saved = ManagerSignupDrafts.Kind.optional(care);
        assertTrue(ManagerSignupDrafts.save(context(), uid, original, original,
                java.util.Collections.singletonMap(care, original)));
        try (var scenario = launch(false)) {
            assertFalse(ManagerSignupDrafts.available(context(), uid + "-wrong", saved));
            assertFalse(ManagerSignupDrafts.available(context(), uid, ManagerSignupDrafts.Kind.PRIVATE));
            assertEquals(QualificationSamples.MAX_EDGE, ManagerSignupDrafts.read(context(), uid, saved).getWidth());
            for (boolean apply : new boolean[]{false, true}) {
                awaitOptional(scenario, R.id.optionalCare, false);
                onView(org.hamcrest.Matchers.allOf(withId(R.id.optionalSignupDraft), isDescendantOfA(withId(R.id.optionalCare))))
                        .perform(scrollTo(), click());
                awaitSheet();
                onView(withText(apply ? R.string.optional_proof_apply : android.R.string.cancel))
                        .inRoot(isDialog()).perform(scrollTo(), click());
                awaitOptional(scenario, R.id.optionalCare, apply);
                assertEquals(!apply, ManagerSignupDrafts.available(context(), uid, saved));
                assertTrue(ManagerSignupDrafts.available(context(), uid, ManagerSignupDrafts.Kind.PROOF));
            }
            assertEquals(0, uploads + drafts + submissions);
        } finally {
            for (var item : ManagerSignupDrafts.Kind.values()) ManagerSignupDrafts.remove(context(), uid, item);
            QualificationSamples.forOwner(uid).set(context(), care, null);
            QualificationSamples.clear();
        }
    }

    @Test public void optionalSamplesCanBeRestoredAndDiscardedWithoutSubmitting() throws Exception {
        Assume.assumeTrue(com.example.bodeul.BuildConfig.INTEGRATED_PREVIEW);
        reviewEnabled = false;
        String uid = "test-" + UUID.randomUUID();
        user = new User(uid, UserRole.MANAGER, "검수", "test@example.test", "01000000000");
        createSample();
        try (FileOutputStream out = new FileOutputStream(sample)) {
            Bitmap image = Bitmap.createBitmap(360, 200, Bitmap.Config.ARGB_8888);
            image.eraseColor(android.graphics.Color.BLUE);
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        int[] slots = {R.id.optionalCare, R.id.optionalPrivate, R.id.optionalDementia};
        try {
            try (var scenario = launch(false)) {
                for (int slot : slots) {
                    openOptional(scenario, slot, false);
                    onView(withId(R.id.qualificationPreviewSave)).inRoot(isDialog()).perform(scrollTo(), click());
                    scenario.onActivity(a -> {
                        assertNotEquals(-1, a.optionalPickerCode);
                        assertTrue(a.getActivityResultRegistry().dispatchResult(a.optionalPickerCode,
                                android.app.Activity.RESULT_OK, new Intent().setData(sampleUri())));
                    });
                    awaitSheet();
                    onView(withText(R.string.optional_proof_apply)).inRoot(isDialog()).perform(scrollTo(), click());
                    awaitOptional(scenario, slot, true);
                    scenario.onActivity(a -> {
                        View row = a.findViewById(slot);
                        assertEquals(View.GONE, row.findViewById(R.id.optionalReviewStatus).getVisibility());
                        assertEquals(View.GONE, row.findViewById(R.id.optionalReviewView).getVisibility());
                        assertEquals(View.GONE, row.findViewById(R.id.optionalReviewSend).getVisibility());
                    });
                }
            }
            QualificationSamples.clear();
            try (var scenario = launch(true)) {
                for (int slot : slots) {
                    openOptional(scenario, slot, true);
                    onView(withText(R.string.optional_proof_remove)).inRoot(isDialog()).perform(scrollTo(), click());
                    awaitOptional(scenario, slot, false);
                }
            }
            assertEquals(0, uploads);
            assertEquals(0, drafts);
            assertEquals(0, submissions);
        } finally {
            var store = QualificationSamples.forOwner(uid);
            for (var key : QualificationSamples.Kind.values()) store.set(context(), key, null);
            QualificationSamples.clear();
        }
    }

    private static void openOptional(ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario,
                                     int slot, boolean filled) {
        awaitOptional(scenario, slot, filled);
        onView(org.hamcrest.Matchers.allOf(withId(R.id.optionalProofSelect), isDescendantOfA(withId(slot))))
                .perform(scrollTo(), click());
    }

    private static void awaitOptional(ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario,
                                      int slot, boolean filled) {
        long deadline = android.os.SystemClock.elapsedRealtime() + 5000;
        var ready = new java.util.concurrent.atomic.AtomicBoolean();
        do {
            scenario.onActivity(a -> {
                View row = a.findViewById(slot);
                android.widget.ImageView photo = row.findViewById(R.id.optionalProofPhoto);
                ready.set(row.findViewById(R.id.optionalProofSelect).isEnabled()
                        && (photo.getDrawable() != null) == filled);
            });
            if (ready.get()) return;
            android.os.SystemClock.sleep(40);
        } while (android.os.SystemClock.elapsedRealtime() < deadline);
        scenario.onActivity(a -> {
            android.view.View row = a.findViewById(slot);
            android.widget.ImageView photo = row.findViewById(R.id.optionalProofPhoto);
            fail("항목=" + a.getResources().getResourceEntryName(slot) + ", 표시=" + row.isShown()
                    + ", 활성=" + row.findViewById(R.id.optionalProofSelect).isEnabled()
                    + ", 기대=" + filled + ", 보관=" + (photo.getDrawable() != null));
        });
    }
    @Test public void pickerCancellationAndRecreationKeepTypeWithoutUploadingTwice() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseType(true);
            assertArrayEquals(new String[]{"image/jpeg", "image/png", "image/webp"}, ManagerDocumentsFigmaPreviewActivity.pickerMimeTypes);
            scenario.recreate();
            scenario.onActivity(a -> a.deliverFile(null));
            assertEquals(0, uploads);
            chooseType(false);
            scenario.recreate();
            deliverSample(scenario);
            scenario.onActivity(a -> a.deliverFile(Uri.parse("content://test/duplicate.png")));
            assertEquals(0, uploads);
            scenario.recreate();
            savePreview();
            assertEquals(1, uploads); assertEquals(ManagerDocumentFileType.LICENSE, uploadedType);
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            scenario.recreate();
            scenario.onActivity(a -> upload.onSuccess(file(ManagerDocumentFileType.LICENSE)));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(isEnabled()));
            assertEquals(1, drafts); assertEquals(0, submissions);
        }
    }
    @Test public void submissionIsSingleFlightAndCompletionSurvivesRecreation() {
        profile = profile(ManagerDocumentStatus.NOT_SUBMITTED, file(ManagerDocumentFileType.LICENSE));
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            onView(withId(R.id.buttonManagerDocumentRequest)).perform(click());
            scenario.onActivity(a -> a.findViewById(R.id.buttonManagerDocumentRequest).performClick());
            scenario.recreate();
            scenario.onActivity(a -> { profile = profile(ManagerDocumentStatus.PENDING_REVIEW, file(ManagerDocumentFileType.LICENSE)); submit.onSuccess(profile); });
            onView(withId(R.id.buttonManagerQualificationCompleteConfirm)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()));
            onView(withId(R.id.buttonManagerQualificationCompleteConfirm)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertTextFits(view.getRootView());
            });
            scenario.recreate();
            awaitSheet();
            onView(withId(R.id.buttonManagerQualificationCompleteConfirm)).inRoot(isDialog()).perform(scrollTo(), click());
            awaitSheet();
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            assertEquals(1, submissions);
        }
    }
    @Test public void managementStatesAndDetailsMatchActualStatus() {
        for (ManagerDocumentStatus status : ManagerDocumentStatus.values()) {
            profile = profile(status, file(ManagerDocumentFileType.NURSING_LICENSE));
            try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
                int body = switch (status) {
                    case NOT_SUBMITTED -> R.string.manager_document_registration_status_body_ready;
                    case PENDING_REVIEW -> R.string.manager_document_registration_status_body_pending;
                    case APPROVED -> R.string.manager_document_registration_status_body_approved;
                    case REJECTED -> R.string.manager_document_registration_status_body_rejected_ready;
                };
                onView(withId(R.id.textManagerDocumentStatusBody)).check(matches(withText(body)));
                geometry(scenario); capture("list-" + status.name().toLowerCase(Locale.ROOT));
                onView(withId(R.id.cardManagerDocumentSummary)).perform(click());
                onView(withId(R.id.documentDetailTitle)).inRoot(isDialog()).check(matches(withText(R.string.manager_document_registration_document_nursing_license)));
                scenario.recreate();
                awaitSheet();
                onView(withId(R.id.documentDetailPreview)).inRoot(isDialog()).check(matches(isEnabled()));
                onView(withId(R.id.documentDetailPreview)).inRoot(isDialog()).perform(scrollTo(), click());
                layout(scenario); capture("detail-" + status.name().toLowerCase(Locale.ROOT));
                onView(withId(R.id.documentDetailClose)).inRoot(isDialog()).perform(click());
                assertEquals(0, uploads); assertEquals(0, submissions);
            }
        }
        assertEquals(4, previews); assertEquals(4, ManagerDocumentsFigmaPreviewActivity.openedPreviews);
    }
    @Test public void emptyManagementRegistrationAndExistingHistoryStayReachable() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            geometry(scenario); capture("empty");
            onView(withId(R.id.cardManagerDocumentSummary)).perform(click());
            confirmSource(true, R.id.signupFiles);
            assertEquals(1, ManagerDocumentsFigmaPreviewActivity.pickerCount);
            scenario.onActivity(a -> a.deliverFile(null));
            onView(withId(R.id.buttonManagerDocumentHistory)).perform(scrollTo(), click());
            assertEquals(ManagerProfileActivity.class.getName(), ManagerDocumentsFigmaPreviewActivity.lastNavigation.getComponent().getClassName());
        }
    }
    @Test public void uploadAndDraftFailureDoNotCreateSubmittedState() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseType(false);
            deliverSample(scenario);
            savePreview();
            scenario.onActivity(a -> upload.onError("테스트 업로드 실패"));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            chooseType(false); failDraft = true;
            deliverSample(scenario);
            savePreview();
            scenario.onActivity(a -> upload.onSuccess(file(ManagerDocumentFileType.LICENSE)));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            assertEquals(2, uploads); assertEquals(1, drafts); assertEquals(0, submissions);
        }
    }
    @Test public void rejectionAllowsRetryButFailureKeepsReviewNote() {
        profile = profile(ManagerDocumentStatus.REJECTED, file(ManagerDocumentFileType.LICENSE));
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            onView(withId(R.id.buttonManagerDocumentRequest)).perform(click());
            scenario.onActivity(a -> submit.onError("테스트 검토 요청 실패"));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(isEnabled()));
            onView(withId(R.id.textManagerDocumentReviewBody)).check(matches(withText(org.hamcrest.Matchers.containsString("다시 확인"))));
            assertEquals(1, submissions);
        }
    }
    @Test public void legacyFileIsReadableButRequiresReplacementBeforeReview() {
        profile = profile(ManagerDocumentStatus.APPROVED, file(ManagerDocumentFileType.HEALTH_CERTIFICATE));
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            onView(withId(R.id.textManagerDocumentSummaryStatus)).check(matches(withText(R.string.final_documents_replacement)));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            onView(withId(R.id.cardManagerDocumentSummary)).perform(click());
            onView(withId(R.id.documentDetailPreview)).perform(scrollTo(), click());
            assertEquals(1, previews); assertEquals(0, submissions);
        }
    }
    @Test public void invalidFilesOverrideStaleReviewStatusOnBothScreens() {
        for (ManagerDocumentStatus status : Arrays.asList(ManagerDocumentStatus.APPROVED, ManagerDocumentStatus.PENDING_REVIEW)) {
            for (boolean management : new boolean[]{false, true}) {
                assertInvalidFileNotice(management, profile(status), R.string.final_documents_add,
                        R.string.manager_document_registration_status_body_not_submitted);
                assertInvalidFileNotice(management, profile(status, file(ManagerDocumentFileType.HEALTH_CERTIFICATE)),
                        R.string.final_documents_replacement, R.string.manager_document_registration_status_body_replacement);
                assertInvalidFileNotice(management, profile(status, file(ManagerDocumentFileType.NURSING_LICENSE), file(ManagerDocumentFileType.LICENSE)),
                        R.string.final_documents_replacement, R.string.manager_document_registration_status_body_replacement);
            }
        }
    }
    private void assertInvalidFileNotice(boolean management, ManagerHomeProfile invalid, int title, int body) {
        profile = invalid;
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(management)) {
            onView(withId(R.id.textManagerDocumentStatusTitle)).check(matches(withText(title)));
            onView(withId(R.id.textManagerDocumentStatusBody)).check(matches(withText(body)));
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
        }
    }
    @Test public void changedAccountWhilePickingCannotUpload() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseType(false);
            user = new User("another", UserRole.MANAGER, "다른 매니저", "another@example.test", "01000000000");
            deliverSample(scenario);
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            assertEquals(0, uploads); assertEquals(0, drafts);
        }
    }
    @Test public void changedAccountWhilePreviewingCannotUpload() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseType(false);
            deliverSample(scenario);
            user = new User("another", UserRole.MANAGER, "다른 매니저", "another@example.test", "01000000000");
            savePreview();
            assertEquals(0, uploads); assertEquals(0, drafts);
        }
    }
    @Test public void cancelledReplacementKeepsImageButClosingPreviewNeverUploads() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseType(true);
            deliverSample(scenario);
            awaitSheet();
            onView(withId(R.id.qualificationPreviewReplace)).inRoot(isDialog()).perform(scrollTo(), click());
            awaitSheet();
            onView(withId(R.id.signupGallery)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> a.deliverFile(null));
            onView(withId(R.id.qualificationPreviewImage)).inRoot(isDialog()).perform(scrollTo());
            onView(withId(R.id.qualificationPreviewClose)).inRoot(isDialog()).perform(scrollTo(), click());
            scenario.recreate();
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            assertEquals(2, ManagerDocumentsFigmaPreviewActivity.pickerCount);
            assertEquals(0, uploads); assertEquals(0, drafts);
        }
    }
    @Test public void editedSourceDoesNotChangeConfirmedUpload() throws Exception {
        try (var scenario = launch(false)) {
            chooseSource(false, R.id.signupGallery);
            deliverSample(scenario);
            Uri source = sampleUri();
            byte[] expected = readImage(source);
            try (FileOutputStream out = new FileOutputStream(sample)) {
                assertTrue(Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.PNG, 100, out));
            }
            assertFalse(Arrays.equals(expected, readImage(source)));
            savePreview();
            assertEquals(1, uploads);
            assertNotEquals(source, uploadedUri);
            assertEquals("image/png", context().getContentResolver().getType(uploadedUri));
            assertArrayEquals(expected, readImage(uploadedUri));
            scenario.onActivity(a -> upload.onError("검수용 전송 실패"));
            assertRemoved(uploadedUri);
            assertTrue(sample.exists());
        }
    }

    @Test public void mislabeledAndOversizedFilesDoNotLeaveSnapshots() throws Exception {
        try (var scenario = launch(false)) {
            createSample();
            Set<String> before = snapshots();
            for (boolean oversized : new boolean[]{false, true}) {
                chooseType(false);
                try (FileOutputStream out = new FileOutputStream(sample)) {
                    assertTrue(Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).compress(
                            oversized ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, out));
                }
                if (oversized) {
                    try (java.io.RandomAccessFile data = new java.io.RandomAccessFile(sample, "rw")) {
                        data.setLength(ManagerDocumentUploadPolicy.MAX_FILE_SIZE_BYTES + 1);
                    }
                }
                scenario.onActivity(a -> a.deliverFile(sampleUri()));
                waitForRead(scenario);
                assertTrue(before.containsAll(snapshots()));
                assertEquals(0, uploads);
            }
        }
    }

    @Test public void cameraCopySurvivesUntilUploadCompletes() throws Exception {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseSource(true, R.id.signupCamera);
            Uri output = ManagerDocumentsFigmaPreviewActivity.cameraOutput;
            assertNotNull(output);
            try (java.io.OutputStream file = context().getContentResolver().openOutputStream(output)) {
                assertTrue(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, file));
            }
            scenario.recreate();
            scenario.onActivity(a -> a.deliverCamera(true));
            waitForRead(scenario);
            assertRemoved(output);
            assertEquals(0, uploads);
            savePreview();
            assertEquals(1, uploads);
            assertEquals(ManagerDocumentFileType.NURSING_LICENSE, uploadedType);
            assertEquals("image/jpeg", context().getContentResolver().getType(uploadedUri));
            assertTrue(readImage(uploadedUri).length > 0);
            scenario.onActivity(a -> upload.onSuccess(file(ManagerDocumentFileType.NURSING_LICENSE)));
            assertRemoved(uploadedUri);
            assertEquals(1, drafts); assertEquals(0, submissions);
        }
    }
    @Test public void invalidPhotoDoesNotUpload() {
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(false)) {
            chooseSource(false, R.id.signupGallery);
            scenario.onActivity(a -> a.deliverFile(Uri.parse("content://test/invalid.png")));
            waitForRead(scenario);
            onView(withId(R.id.buttonManagerDocumentRequest)).check(matches(not(isEnabled())));
            assertEquals(0, uploads); assertEquals(0, drafts);
        }
    }
    @Test public void nonManagerCannotReadOrUploadDocuments() {
        user = new User("patient", UserRole.PATIENT, "환자", "patient@example.test", "01000000000");
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            onView(withId(R.id.managerDocumentStatePanel)).check(matches(isDisplayed()));
            scenario.onActivity(a -> a.onDocumentUploadRequested(ManagerDocumentFileType.LICENSE));
            assertEquals(0, reads); assertEquals(0, uploads);
            capture("permission");
        }
    }
    @Test public void retryAndLateReadNeverExposeStoppedAccount() {
        failRead = true;
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            onView(withText(R.string.state_action_retry)).perform(scrollTo(), click());
            assertEquals(2, reads);
            failRead = false; delayRead = true;
            onView(withText(R.string.state_action_retry)).perform(scrollTo(), click());
            scenario.moveToState(Lifecycle.State.CREATED);
            user = new User("patient", UserRole.PATIENT, "환자", "patient@example.test", "01000000000");
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> pendingReads.get(0).onSuccess(new ManagerDocumentOverview(user, profile(ManagerDocumentStatus.APPROVED, file(ManagerDocumentFileType.LICENSE)))));
            onView(withId(R.id.managerDocumentContentContainer)).check(matches(not(isDisplayed())));
            onView(withId(R.id.managerDocumentStatePanel)).check(matches(isDisplayed()));
            assertEquals(0, uploads); assertEquals(0, submissions);
        }
    }
    @Test public void longFilenameAndNoteRemainReadableInDetail() {
        ManagerDocumentFileMetadata file = new ManagerDocumentFileMetadata(ManagerDocumentFileType.LICENSE,
                "manager-documents/owner/license/sample.png", "매우긴자격증파일이름과추가확인내용을포함한서류이미지.png", "image/png", 100, "");
        profile = new ManagerHomeProfile("", "", ManagerDocumentStatus.REJECTED,
                "서류의 전체 내용이 보이도록 다시 확인해주세요.\n자격증 번호와 이름이 잘리지 않아야 합니다.\n주민등록번호는 가려주세요.", 100, 100, "검토 담당자", Collections.singletonList(file));
        try (ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario = launch(true)) {
            geometry(scenario);
            onView(withId(R.id.cardManagerDocumentSummary)).perform(click());
            onView(withId(R.id.documentDetailReplace)).perform(scrollTo());
            onView(withId(R.id.documentDetailContent)).check((view, error) -> { if (error != null) throw error; assertTextFits(view); });
            capture("detail-long");
        }
    }
    private void chooseType(boolean nursing) {
        chooseSource(nursing, R.id.signupFiles);
    }
    private void chooseSource(boolean nursing, int source) {
        onView(withId(R.id.buttonManagerDocumentPrimaryUpload)).perform(scrollTo(), click());
        confirmSource(nursing, source);
    }
    private void confirmSource(boolean nursing, int source) {
        awaitSheet();
        onView(withText(nursing ? R.string.manager_document_registration_document_nursing_license : R.string.manager_document_registration_document_elderly_care_license)).inRoot(isDialog()).perform(click());
        awaitSheet();
        onView(withId(R.id.qualificationNoticeConfirm)).inRoot(isDialog()).perform(click());
        awaitSheet();
        onView(withId(source)).inRoot(isDialog()).perform(scrollTo(), click());
    }
    // 기본 애니메이션이 켜진 기기에서 닫히는 시트가 다음 클릭을 받지 않게 한다.
    private static void awaitSheet() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.waitForIdleSync();
        try { instrumentation.getUiAutomation().waitForIdle(350, 5000); }
        catch (java.util.concurrent.TimeoutException e) { throw new AssertionError(e); }
    }
    private static byte[] readImage(Uri uri) throws java.io.IOException {
        try (java.io.InputStream file = context().getContentResolver().openInputStream(uri)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int count; (count = file.read(buffer)) != -1;) out.write(buffer, 0, count);
            return out.toByteArray();
        }
    }
    private static void assertRemoved(Uri uri) throws java.io.IOException {
        try (java.io.InputStream ignored = context().getContentResolver().openInputStream(uri)) {
            fail("서류 임시 파일이 남았습니다.");
        } catch (java.io.FileNotFoundException expected) {
            // 파일 제공자를 통해 다시 열 수 없어야 한다.
        }
    }
    private Set<String> snapshots() {
        String[] names = sample.getParentFile().list((dir, name) -> name.startsWith("proof-"));
        assertNotNull(names);
        return new HashSet<>(Arrays.asList(names));
    }
    private Uri sampleUri() {
        return FileProvider.getUriForFile(context(), context().getPackageName() + ".fileprovider", sample);
    }
    private void createSample() throws java.io.IOException {
        File dir = new File(context().getCacheDir(), "qualification-capture");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        sample = File.createTempFile("test-", ".png", dir);
    }
    private void deliverSample(ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario) {
        try {
            if (sample == null) {
                createSample();
                try (FileOutputStream output = new FileOutputStream(sample)) {
                    assertTrue(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output));
                }
            }
            scenario.onActivity(a -> a.deliverFile(sampleUri()));
            waitForRead(scenario);
        } catch (java.io.IOException error) { throw new AssertionError(error); }
    }
    private static void waitForRead(ActivityScenario<ManagerDocumentsFigmaPreviewActivity> scenario) {
        CountDownLatch ready = new CountDownLatch(1);
        scenario.onActivity(a -> {
            View progress = a.findViewById(R.id.progressManagerDocumentRegistration);
            progress.postOnAnimation(new Runnable() {
                @Override public void run() {
                    if (progress.getVisibility() != View.VISIBLE) ready.countDown();
                    else if (progress.isAttachedToWindow()) progress.postOnAnimation(this);
                }
            });
        });
        try { assertTrue(ready.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException e) { throw new AssertionError(e); }
    }
    private static void savePreview() {
        awaitSheet();
        onView(withId(R.id.qualificationPreviewContent)).inRoot(isDialog()).check((v, error) -> {
            if (error != null) throw error;
            assertTextFits(v);
        });
        onView(withId(R.id.qualificationPreviewSave)).inRoot(isDialog()).perform(scrollTo(), click());
    }
    private ActivityScenario<ManagerDocumentsFigmaPreviewActivity> launch(boolean management) {
        Intent intent = management ? ManagerDocumentRegistrationActivity.createManagementIntent(context()) : ManagerDocumentRegistrationActivity.createIntent(context());
        return ActivityScenario.launch(intent.setClass(context(), ManagerDocumentsFigmaPreviewActivity.class));
    }
    private static ManagerHomeProfile profile(ManagerDocumentStatus status, ManagerDocumentFileMetadata... files) {
        return new ManagerHomeProfile("자격 증빙", "", status, status == ManagerDocumentStatus.REJECTED ? "서류 내용을 다시 확인해주세요." : "", 100, 100, "검토 담당자", Arrays.asList(files));
    }
    private static ManagerDocumentFileMetadata file(ManagerDocumentFileType type) {
        return new ManagerDocumentFileMetadata(type, "manager-documents/owner/" + type.getStorageKey() + "/sample.png", "자격증.png", "image/png", 100, "");
    }
    private static Context context() { return InstrumentationRegistry.getInstrumentation().getTargetContext(); }
    private static void geometry(ActivityScenario<?> scenario) {
        layout(scenario);
        scenario.onActivity(a -> {
            assertTextFits(a.findViewById(R.id.managerDocumentRoot));
            View button = a.findViewById(R.id.buttonManagerDocumentRequest);
            Rect bounds = new Rect(); assertTrue(button.getGlobalVisibleRect(bounds)); assertEquals(button.getHeight(), bounds.height());
            int background = button.isEnabled() ? R.color.final_brand_primary : R.color.final_input_surface;
            assertTrue(ColorUtils.calculateContrast(((TextView) button).getCurrentTextColor(), a.getColor(background)) >= 4.5);
        });
    }
    private static void assertTextFits(View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            if (text.getLayout() != null) {
                assertTrue("세로 잘림: " + text.getText(), text.getLayout().getHeight() <= text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom());
                for (int i = 0; i < text.getLineCount(); i++) {
                    assertEquals("말줄임: " + text.getText(), 0, text.getLayout().getEllipsisCount(i));
                    assertTrue("가로 잘림: " + text.getText(), text.getLayout().getLineMax(i) <= text.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight() + 1);
                }
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) assertTextFits(((ViewGroup) view).getChildAt(i));
    }
    private static void layout(ActivityScenario<?> scenario) {
        CountDownLatch latch = new CountDownLatch(1);
        scenario.onActivity(a -> a.getWindow().getDecorView().postOnAnimation(() -> a.getWindow().getDecorView().postOnAnimation(latch::countDown)));
        try { assertTrue(latch.await(5, TimeUnit.SECONDS)); } catch (InterruptedException e) { throw new AssertionError(e); }
    }
    private static void capture(String name) {
        String prefix = InstrumentationRegistry.getArguments().getString("captureDocuments");
        if (prefix == null) return;
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        try { InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(250, 5000); }
        catch (java.util.concurrent.TimeoutException error) { throw new AssertionError(error); }
        Bitmap bitmap = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(bitmap);
        File dir = new File(context().getFilesDir(), "documents-captures"); dir.mkdirs();
        try (FileOutputStream stream = new FileOutputStream(new File(dir, prefix + "-" + name + ".png"))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream); }
        catch (Exception error) { throw new AssertionError(error); }
        finally { bitmap.recycle(); }
    }
}
