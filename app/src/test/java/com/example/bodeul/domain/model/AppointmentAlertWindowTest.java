package com.example.bodeul.domain.model;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AppointmentAlertWindowTest {
    private final AppointmentAlertWindow window = new AppointmentAlertWindow();
    private final long now = 1_000_000L;
    private final AppointmentNotice matched = new AppointmentNotice("qa", AppointmentNotice.Kind.MATCHED,
            now + 60_000, now - 1000, 0);

    @Test public void matchThenDueOnlyOnceEach() {
        assertEquals(new AppointmentAlertWindow.Alerts(true, false), window.take("a", List.of(matched), now));
        assertEquals(new AppointmentAlertWindow.Alerts(false, false), window.take("a", List.of(matched), now + 1));
        assertEquals(new AppointmentAlertWindow.Alerts(false, true), window.take("a", List.of(matched), now + 60_000));
        assertEquals(new AppointmentAlertWindow.Alerts(false, false), window.take("a", List.of(matched), now + 61_000));
        assertEquals(new AppointmentAlertWindow.Alerts(false, true), window.take("b", List.of(matched), now + 61_000));
    }

    @Test public void staleCanceledAndEndedEventsDoNotProduceAlerts() {
        var quiet = new AppointmentAlertWindow.Alerts(false, false);
        assertEquals(quiet, window.take("a", List.of(matched), now + 360_000));
        for (var kind : AppointmentNotice.Kind.values()) {
            if (kind == AppointmentNotice.Kind.MATCHED) continue;
            var notice = new AppointmentNotice("qa", kind, now - 1000, now - 1000, 0);
            assertEquals(quiet, window.take("a", List.of(notice), now));
        }
    }
}
