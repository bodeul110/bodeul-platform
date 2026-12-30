package com.example.bodeul.ui.booking;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.coreapi.PatientLocationRepository;
import com.example.bodeul.data.coreapi.PatientLocationRepository.State;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.text.DateFormat;
import java.util.Date;

public final class PatientLocationActivity extends AppCompatActivity {
    private PatientLocationController controller;
    private PatientLocationMap map;
    private TextView status;
    private Button action;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!BuildConfig.INTEGRATED_PREVIEW) { finish(); return; }
        EdgeToEdge.enable(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        setContentView(R.layout.activity_patient_location);
        BookingCompletionInsets.apply(findViewById(R.id.locationRoot));
        findViewById(R.id.locationBack).setOnClickListener(v -> finish());
        boolean patient = getIntent().getBooleanExtra("patient", false);
        String session = getIntent().getStringExtra("session");
        String user = getIntent().getStringExtra("account");
        if (session == null || user == null) { finish(); return; }
        try {
            controller = new PatientLocationController(this, patient,
                    new PatientLocationRepository(this, user, session));
        } catch (IllegalArgumentException invalid) {
            finish();
            return;
        }
        status = findViewById(R.id.locationStatus);
        action = findViewById(R.id.locationAction);
        ((TextView) findViewById(R.id.locationHint)).setText(patient
                ? R.string.location_patient_hint : R.string.location_guardian_hint);
        map = new PatientLocationMap(this);
        var permissions = registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
            if (hasPermission()) controller.begin();
            else render(R.string.location_retry, null, false, true);
        });
        action.setOnClickListener(v -> {
            if (!patient) { controller.refresh(); return; }
            if (controller.canStop()) { controller.stop(); return; }
            if (!controller.canBegin()) { controller.refresh(); return; }
            new MaterialAlertDialogBuilder(this).setTitle(R.string.location_start)
                    .setMessage(R.string.location_confirm)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.location_start, (dialog, which) -> {
                        if (hasPermission()) controller.begin();
                        else permissions.launch(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION});
                    }).show();
        });
    }

    private boolean hasPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    void render(int message, State state, boolean stop, boolean enabled) {
        if (isFinishing() || isDestroyed()) return;
        boolean point = state != null && state.sharing() && state.capturedAt() > 0
                && state.latitude() != null && state.longitude() != null
                && state.expiresAt() > System.currentTimeMillis();
        status.setText(point ? getString(R.string.location_at, DateFormat.getTimeInstance()
                .format(new Date(state.capturedAt()))) : getString(message));
        action.setText(stop ? R.string.location_stop
                : controller.canBegin() ? R.string.location_start : R.string.location_refresh);
        action.setEnabled(enabled);
        if (point) map.show(state.latitude(), state.longitude());
        else map.clear();
    }

    @Override protected void onStart() {
        super.onStart();
        if (controller != null) controller.open();
    }

    @Override protected void onStop() {
        if (controller != null) controller.close();
        if (map != null) map.clear();
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (map != null) map.resume();
    }

    @Override protected void onPause() {
        if (map != null) map.pause();
        super.onPause();
    }
}
