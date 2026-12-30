package com.example.bodeul.ui.manager;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.example.bodeul.R;
import com.example.bodeul.ui.common.HospitalThumbnail;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.ManagerHomeProfile;
import com.example.bodeul.domain.model.ManagerSchedule;
import com.example.bodeul.domain.model.ManagerSchedule.Action;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.ui.common.FinalHomeNoticeBinder;
import com.example.bodeul.ui.home.ClientHomeNoticeProvider;
import com.example.bodeul.domain.model.UserRole;
import java.util.List;
import java.util.function.Consumer;

/** 완성본 매니저 홈의 표시만 담당하며 조회와 화면 이동은 Activity에 위임한다. */
public final class ManagerHomeDashboardBinder {
    private final Context context;
    private final View root;

    public ManagerHomeDashboardBinder(Context context, View root) {
        this.context = context;
        this.root = root;
        FinalHomeNoticeBinder.bind(context, root.findViewById(R.id.layoutManagerNoticeContainer),
                new ClientHomeNoticeProvider().createNotices(UserRole.MANAGER));
    }

    public void bindUser(User user, @Nullable ManagerHomeProfile profile, boolean profileFailed) {
        ManagerDocumentDisplayState documents = profile == null ? null : ManagerDocumentDisplayState.from(profile);
        boolean pending = documents == ManagerDocumentDisplayState.PENDING;
        boolean showRegistration = !pending && documents != ManagerDocumentDisplayState.APPROVED
                && (profile != null || profileFailed);
        String name = TextUtils.isEmpty(user.getName()) ? context.getString(R.string.final_manager_name_fallback) : user.getName();
        text(R.id.textManagerGreeting, context.getString(
                pending ? R.string.final_manager_review_greeting : R.string.final_manager_greeting, name));
        text(R.id.textManagerSubtitle, context.getString(
                pending ? R.string.final_manager_review_subtitle : R.string.final_manager_subtitle));
        root.findViewById(R.id.buttonManagerProfile).setVisibility(pending ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.cardManagerMatching).setVisibility(pending ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.textManagerCountState).setVisibility(pending ? View.GONE : View.VISIBLE);
        if (pending) root.findViewById(R.id.buttonManagerCountRetry).setVisibility(View.GONE);
        root.findViewById(R.id.buttonManagerDocuments).setVisibility(showRegistration ? View.VISIBLE : View.GONE);
        text(R.id.textManagerDocuments, context.getString(documents == ManagerDocumentDisplayState.REJECTED
                ? R.string.manager_document_status_rejected : R.string.final_manager_docs));
    }

    public void bindCounts(@Nullable ManagerMatchingOverview overview, boolean failed) {
        int[] views = {R.id.textManagerOngoingCount, R.id.textManagerCompletedCount, R.id.textManagerCanceledCount};
        ManagerMatchingOverview.Filter[] filters = {ManagerMatchingOverview.Filter.ONGOING,
                ManagerMatchingOverview.Filter.COMPLETED, ManagerMatchingOverview.Filter.CANCELED};
        for (int i = 0; i < views.length; i++) text(views[i], overview == null
                ? context.getString(R.string.final_manager_unknown_count) : String.valueOf(overview.count(filters[i])));
        text(R.id.textManagerCountState, context.getString(overview != null ? R.string.final_manager_recent_scope
                : failed ? R.string.final_manager_count_error : R.string.final_manager_count_loading));
        root.findViewById(R.id.buttonManagerCountRetry).setVisibility(failed ? View.VISIBLE : View.GONE);
    }

    public void bindSession(@Nullable ManagerHomeScreenModel model, boolean loaded, boolean failed) {
        boolean active = model != null && model.hasActiveSession();
        root.findViewById(R.id.layoutManagerActiveSession).setVisibility(active || !loaded || failed ? View.VISIBLE : View.GONE);
        if (active) {
            ManagerHomeHeroModel hero = model.getHeroModel();
            text(R.id.textManagerActiveTitle, hero.getTitleText());
            String body = hero.getStatusText() + "\n" + hero.getBodyText();
            ManagerHomeLiveFeedModel feed = model.getLiveFeedModel();
            if (feed != null) body += "\n" + feed.getTimeText() + "\n" + feed.getTitleText()
                    + "\n" + feed.getSubtitleText() + "\n" + feed.getNoteText() + "\n" + feed.getFooterText();
            text(R.id.textManagerActiveBody, body);
            text(R.id.buttonManagerHeroPrimary, hero.getActionText());
        } else {
            text(R.id.textManagerActiveTitle, context.getString(failed
                    ? R.string.final_manager_session_error : R.string.final_manager_session_loading));
            text(R.id.textManagerActiveBody, "");
            text(R.id.buttonManagerHeroPrimary, context.getString(R.string.state_action_retry));
        }
        root.findViewById(R.id.buttonManagerHeroPrimary).setVisibility(active || failed ? View.VISIBLE : View.GONE);
    }

    public void bindAppointments(@Nullable ManagerMatchingOverview overview, boolean failed,
                                 boolean calendar, String date, ManagerMatchingOverview.Filter filter,
                                 @Nullable ManagerSchedule schedule, @Nullable String localRequestId,
                                 Consumer<String> openGuide, Consumer<String> openChat, Consumer<String> openDetail) {
        text(R.id.textManagerAppointmentsTitle, context.getString(calendar
                ? R.string.final_home_calendar : R.string.final_manager_matching_history));
        root.findViewById(R.id.calendarManagerAppointments).setVisibility(calendar ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.textManagerSelectedDate).setVisibility(calendar ? View.VISIBLE : View.GONE);
        text(R.id.textManagerSelectedDate, date);
        root.findViewById(R.id.textManagerUndated).setVisibility(calendar && overview != null && overview.hasUndatedRequests()
                ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.buttonManagerScheduleNote).setVisibility(calendar ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.textManagerScheduleNote).setVisibility(calendar ? View.VISIBLE : View.GONE);
        RadioGroup tabs = root.findViewById(R.id.chipsManagerMatching);
        boolean showAll = calendar || filter == ManagerMatchingOverview.Filter.ALL;
        tabs.findViewById(R.id.chipManagerAll).setVisibility(showAll ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.buttonManagerMatchingAll).setVisibility(showAll ? View.GONE : View.VISIBLE);
        tabs.check(switch (filter) {
            case ALL -> R.id.chipManagerAll;
            case ONGOING -> R.id.chipManagerOngoing;
            case COMPLETED -> R.id.chipManagerCompleted;
            case CANCELED -> R.id.chipManagerCanceled;
        });
        LinearLayout list = root.findViewById(R.id.layoutManagerAppointmentsList);
        list.removeAllViews();
        List<AppointmentRequest> requests = overview == null ? java.util.Collections.emptyList()
                : overview.select(filter, calendar ? date : null);
        int state = overview == null ? (failed ? R.string.final_manager_count_error : R.string.final_manager_count_loading)
                : overview.count(ManagerMatchingOverview.Filter.ALL) == 0 ? R.string.final_manager_empty_matches
                : R.string.final_manager_filtered_empty;
        boolean unavailable = schedule != null && schedule.actionsUnavailable && !requests.isEmpty();
        text(R.id.textManagerAppointmentsState, context.getString(unavailable ? R.string.manager_schedule_retry : state));
        root.findViewById(R.id.textManagerAppointmentsState).setVisibility(requests.isEmpty() || unavailable ? View.VISIBLE : View.GONE);
        for (AppointmentRequest request : requests) {
            View row = LayoutInflater.from(context).inflate(R.layout.item_manager_matching, list, false);
            HospitalThumbnail.bind(row.findViewById(R.id.imageManagerMatchingHospital), request.getHospitalName());
            ((TextView) row.findViewById(R.id.textManagerMatchingStatus)).setText(statusLabel(request.getStatus()));
            ((TextView) row.findViewById(R.id.textManagerMatchingHospital)).setText(orMissing(request.getHospitalName()));
            ((TextView) row.findViewById(R.id.textManagerMatchingDepartment)).setText(orMissing(request.getDepartmentName()));
            ((TextView) row.findViewById(R.id.textManagerMatchingDetails)).setText(context.getString(
                    R.string.manager_schedule_meeting, orMissing(request.getAppointmentAt()), orMissing(request.getMeetingPlace())));
            String id = request.getId();
            if (request.getStatus() != null && request.getStatus() != AppointmentStatus.REQUESTED && !TextUtils.isEmpty(id)) {
                row.setOnClickListener(v -> openDetail.accept(id));
                ViewCompat.replaceAccessibilityAction(row, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
                        context.getString(R.string.assignment_detail_action), (view, arguments) -> view.performClick());
            } else {
                row.setFocusable(false);
                ((TextView) row.findViewById(R.id.textManagerMatchingStatus))
                        .setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, 0, 0);
            }
            Action action = schedule == null ? Action.NONE : schedule.actionFor(id);
            if (localRequestId != null && localRequestId.equals(id)) action = Action.RESUME;
            View chat = row.findViewById(R.id.buttonManagerMatchingChat);
            TextView guide = row.findViewById(R.id.buttonManagerMatchingGuide);
            chat.setVisibility(action.allowsChat() ? View.VISIBLE : View.GONE);
            if (action.allowsChat()) chat.setOnClickListener(v -> openChat.accept(id));
            guide.setVisibility(action != Action.NONE ? View.VISIBLE : View.GONE);
            if (action != Action.NONE) {
                guide.setText(guideLabel(action));
                guide.setOnClickListener(v -> openGuide.accept(id));
            }
            if (action.allowsChat()) {
                ManagerMatchBinder.stackIfCompact(row.findViewById(R.id.layoutManagerMatchingButtons));
            }
            list.addView(row);
        }
    }

    static int guideLabel(Action action) {
        return action == Action.START ? R.string.manager_schedule_start
                : action == Action.JOURNAL ? R.string.manager_schedule_journal
                : action == Action.REPORT_RETRY ? R.string.manager_schedule_report_retry
                : R.string.manager_schedule_resume;
    }

    static int statusLabel(@Nullable AppointmentStatus status) {
        if (status == AppointmentStatus.REQUESTED) return R.string.final_manager_item_requested;
        if (status == AppointmentStatus.MATCHED) return R.string.manager_schedule_matched;
        if (status == AppointmentStatus.IN_PROGRESS) return R.string.manager_schedule_ongoing;
        if (status == AppointmentStatus.COMPLETED) return R.string.final_manager_completed;
        if (status == AppointmentStatus.CANCELED) return R.string.final_manager_canceled;
        return R.string.final_manager_item_missing;
    }

    private String orMissing(String value) {
        return TextUtils.isEmpty(value) ? context.getString(R.string.final_manager_item_missing) : value;
    }

    private void text(int id, CharSequence text) { ((TextView) root.findViewById(id)).setText(text); }
}
