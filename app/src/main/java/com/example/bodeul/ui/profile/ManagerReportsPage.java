package com.example.bodeul.ui.profile;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.ViewCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.ManagerRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.AppointmentRequest;
import com.example.bodeul.domain.model.AppointmentRequestDetail;
import com.example.bodeul.domain.model.AppointmentStatus;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.booking.BookingAppointmentDateTime;
import com.example.bodeul.ui.common.DetailViews;
import com.example.bodeul.ui.report.FinalReportActivity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 목록에는 매니저 본인의 완료 이력에서 이름과 진료일만 남긴다. 상세는 탭할 때 다시 인가한다. */
final class ManagerReportsPage {
    record Row(String id, String name, String month, String day, String sortKey) {}

    static List<Row> entries(List<AppointmentRequestDetail> history) {
        List<Row> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AppointmentRequestDetail item : history) {
            AppointmentRequest request = item == null ? null : item.getAppointmentRequest();
            if (request == null || request.getStatus() != AppointmentStatus.COMPLETED
                    || request.getId() == null || request.getId().trim().isEmpty() || !seen.add(request.getId())) continue;
            String name = request.getPatientName();
            String at = request.getAppointmentAt();
            String month = BookingAppointmentDateTime.display(at, "yyyy년 M월");
            rows.add(new Row(request.getId(), name == null ? "" : name.trim(), month,
                    BookingAppointmentDateTime.display(at, "yy.MM.dd(E)"), month.isEmpty() ? "" : at.trim()));
        }
        rows.sort(Comparator.comparing(Row::sortKey).reversed());
        return rows;
    }

    private final SettingsDetailActivity screen;
    private final int attempt;
    private final LinearLayout body;

    ManagerReportsPage(SettingsDetailActivity screen, int attempt) {
        this.screen = screen;
        this.attempt = attempt;
        body = screen.content;
    }

    private boolean current() {
        return screen.isCurrent(attempt) && screen.user != null && screen.user.getRole() == UserRole.MANAGER;
    }

    void load(ManagerRepository repository) {
        if (!current() || repository == null) { screen.showError(); return; }
        repository.getManagerHistoryDetails(screen.user.getId(), new RepositoryCallback<>() {
            @Override public void onSuccess(List<AppointmentRequestDetail> result) {
                if (!current()) return;
                if (result == null) { onError(""); return; }
                screen.ready();
                List<Row> rows = entries(result);
                if (rows.isEmpty()) label(R.string.finish_reports_empty);
                String previous = null;
                for (Row row : rows) {
                    if (!row.month().equals(previous)) {
                        DetailViews.space(body, previous == null ? 24 : 40);
                        TextView month = DetailViews.text(body, row.month().isEmpty()
                                ? screen.getText(R.string.finish_unknown_date) : row.month(), R.style.FinalSettingsLabel);
                        month.setTextSize(15);
                        DetailViews.muted(month);
                        ViewCompat.setAccessibilityHeading(month, true);
                        previous = row.month();
                    }
                    addRow(row);
                }
            }

            @Override public void onError(String ignored) {
                if (!current()) return;
                screen.ready();
                label(R.string.finish_reports_load_error);
                DetailViews.action(body, R.string.final_profile_retry, screen::reload);
            }
        });
    }

    private void label(int message) {
        DetailViews.space(body, 28);
        DetailViews.muted(DetailViews.text(body, screen.getText(message), R.style.FinalProfileBody));
        DetailViews.space(body, 24);
    }

    private void addRow(Row row) {
        View card = screen.getLayoutInflater().inflate(R.layout.item_companion_report, body, false);
        ((TextView) card.findViewById(R.id.reportRowTitle)).setText(row.name().isEmpty()
                ? screen.getText(R.string.finish_report_no_name) : screen.getString(R.string.finish_report_person, row.name()));
        ((TextView) card.findViewById(R.id.reportRowDate)).setText(row.day().isEmpty()
                ? screen.getText(R.string.finish_unknown_date) : row.day());
        card.setOnClickListener(v -> {
            if (current()) screen.startActivity(FinalReportActivity.createIntent(screen, row.id()));
        });
        body.addView(card);
        DetailViews.line(body);
    }
}
