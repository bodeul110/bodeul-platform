package com.example.bodeul.ui.notifications;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.ServiceLocator;
import com.example.bodeul.domain.model.AppointmentNotice;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.booking.BookingStatusActivity;
import com.example.bodeul.ui.manager.ManagerAssignmentActivity;
import com.example.bodeul.ui.support.ClientSupportActivity;
import com.example.bodeul.ui.support.SupportSource;
import com.example.bodeul.ui.support.SupportTicket;

import java.util.ArrayList;
import java.util.List;

public class AppointmentInboxActivity extends AppCompatActivity {
    private ListView list;
    private TextView status, support;
    private View progress, retry;
    private int generation;
    private final Runnable refresh = this::reload;

    public static Intent createIntent(Context context) {
        return new Intent(context, AppointmentInboxActivity.class);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_appointment_inbox);
        View root = findViewById(R.id.inboxRoot);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
        list = findViewById(R.id.inboxList);
        status = findViewById(R.id.inboxStatus);
        support = findViewById(R.id.inboxSupport);
        retry = findViewById(R.id.inboxRetry);
        progress = findViewById(R.id.inboxProgress);
        retry.setOnClickListener(v -> reload());
        findViewById(R.id.inboxBack).setOnClickListener(v -> finish());
    }

    @Override protected void onStart() {
        super.onStart();
        reload();
    }

    @Override protected void onStop() {
        clear();
        super.onStop();
    }

    private void clear() {
        generation++;
        list.removeCallbacks(refresh);
        list.setOnItemClickListener(null);
        list.setAdapter(null);
        support.setOnClickListener(null);
        support.setVisibility(View.GONE);
        support.setText(null);
        status.setVisibility(View.GONE);
        retry.setVisibility(View.GONE);
    }

    private void reload() {
        clear();
        int attempt = generation;
        progress.setVisibility(View.VISIBLE);
        loadUser(new RepositoryCallback<User>() {
            @Override public void onSuccess(User user) {
                if (attempt != generation) return;
                if (user == null || user.getId() == null || user.getId().isEmpty()
                        || (user.getRole() != UserRole.PATIENT && user.getRole() != UserRole.GUARDIAN
                        && user.getRole() != UserRole.MANAGER)) {
                    showError(R.string.inbox_auth_error);
                    return;
                }
                if (user.getRole() != UserRole.MANAGER) showSupport(user, attempt);
                loadNotices(user, new RepositoryCallback<List<AppointmentNotice>>() {
                    @Override public void onSuccess(List<AppointmentNotice> notices) {
                        if (attempt == generation) render(user.getRole(), notices);
                    }
                    @Override public void onError(String message) {
                        if (attempt == generation) showError(R.string.inbox_error);
                    }
                });
            }
            @Override public void onError(String message) {
                if (attempt == generation) showError(R.string.inbox_auth_error);
            }
        });
    }

    private void showSupport(User user, int attempt) {
        loadUnread(user, new RepositoryCallback<Integer>() {
            @Override public void onSuccess(Integer count) {
                if (attempt != generation || count == null || count <= 0) return;
                showLink(getString(R.string.final_home_unread, count));
            }
            @Override public void onError(String message) {
                if (attempt == generation) showLink(getString(R.string.inbox_support));
            }
            private void showLink(String title) {
                support.setText(title);
                support.setVisibility(View.VISIBLE);
                support.setOnClickListener(v -> startActivity(ClientSupportActivity.createIntent(
                        AppointmentInboxActivity.this, null)));
            }
        });
    }

    private void render(UserRole role, List<AppointmentNotice> notices) {
        progress.setVisibility(View.GONE);
        boolean preview = previewEnabled();
        long now = System.currentTimeMillis();
        long nextExpiry = Long.MAX_VALUE;
        List<AppointmentNotice> visible = new ArrayList<>();
        for (AppointmentNotice item : notices) {
            if (!item.visibleTo(role, now, preview)) continue;
            if (item.kind() == AppointmentNotice.Kind.PREVIEW_DEPOSIT_DUE) {
                nextExpiry = Math.min(nextExpiry, item.deadlineMillis());
            }
            visible.add(item);
        }
        if (visible.isEmpty()) {
            status.setText(R.string.inbox_empty);
            status.setVisibility(View.VISIBLE);
            return;
        }
        if (nextExpiry != Long.MAX_VALUE) list.postDelayed(refresh, nextExpiry - now);
        AppointmentNoticeAdapter adapter = new AppointmentNoticeAdapter(visible, role);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            AppointmentNotice item = adapter.getItem(position);
            if (!item.visibleTo(role, System.currentTimeMillis(), preview)) {
                reload();
                return;
            }
            startActivity(role == UserRole.MANAGER
                    ? ManagerAssignmentActivity.createIntent(this, item.appointmentId())
                    : BookingStatusActivity.createIntent(this, item.appointmentId()));
        });
    }

    private void showError(int title) {
        progress.setVisibility(View.GONE);
        status.setText(title);
        status.setVisibility(View.VISIBLE);
        retry.setVisibility(View.VISIBLE);
    }

    protected void loadUser(RepositoryCallback<User> callback) {
        ServiceLocator.provideAuthRepository(this).getCurrentUser(callback);
    }

    protected void loadNotices(User user, RepositoryCallback<List<AppointmentNotice>> callback) {
        ServiceLocator.provideBookingRepository(this).getAppointmentNotices(user, callback);
    }

    protected boolean previewEnabled() {
        return ServiceLocator.provideBookingRepository(this).isMatchPaymentPreviewEnabled();
    }

    protected void loadUnread(User user, RepositoryCallback<Integer> callback) {
        SupportSource source = new SupportSource(ServiceLocator.provideClientSupportRepository(this),
                ServiceLocator.provideBookingRepository(this));
        source.load(user, new RepositoryCallback<List<SupportTicket>>() {
            @Override public void onSuccess(List<SupportTicket> tickets) {
                int count = 0;
                for (SupportTicket ticket : tickets) if (ticket.unread) count++;
                callback.onSuccess(count);
            }
            @Override public void onError(String message) { callback.onError(message); }
        });
    }
}
