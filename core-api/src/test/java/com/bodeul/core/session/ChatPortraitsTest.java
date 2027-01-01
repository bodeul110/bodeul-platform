package com.bodeul.core.session;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.consent.AdultPatientGuardianSharingPolicy.InformationScope;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class ChatPortraitsTest {
    private final UUID patient = UUID.randomUUID();
    private final UUID manager = UUID.randomUUID();
    private final UUID guardian = UUID.randomUUID();
    private final UUID room = UUID.randomUUID();
    private final UUID restricted = UUID.randomUUID();

    @Test
    void consentRevokedDuringApprovalCheckHidesTheWholeRoom() {
        var active = new AtomicBoolean(true);
        var row = new ChatActivitySource.Room(room, null, patient, guardian, manager, false, null, 0, null);
        var service = new ChatActivityService((id, role, previews) -> List.of(row),
                (user, id, p, g, scope) -> active.get());
        service.attachPortraits((actor, assignments) -> {
            active.set(false);
            return Map.of(room, new byte[6272]);
        });
        assertThat(service.withPortraits(new AppUser(guardian, "guardian", AppUserRole.GUARDIAN))).isEmpty();
    }

    @Test
    void onlyOptedInActiveAuthorizedRoomsFetchPortraits() {
        var rows = List.of(
                new ChatActivitySource.Room(room, null, patient, guardian, manager, false, null, 0, null),
                new ChatActivitySource.Room(restricted, null, patient, guardian, manager, false, null, 0, null),
                new ChatActivitySource.Room(UUID.randomUUID(), null, patient, guardian, manager, true, null, 0, null));
        var service = new ChatActivityService((id, role, previews) -> rows,
                (user, id, p, g, scope) -> scope != InformationScope.CHAT || room.equals(id));
        var observer = new AppUser(guardian, "guardian", AppUserRole.GUARDIAN);
        var counter = new AtomicInteger();
        byte[] pixels = new byte[6272];
        service.attachPortraits((actor, assignments) -> {
            counter.incrementAndGet();
            assertThat(assignments).isEqualTo(Map.of(room, manager));
            return Map.of(room, pixels);
        });
        assertThat(service.list(observer, true)).singleElement().satisfies(i -> assertThat(i.portrait()).isNull());
        assertThat(service.withPortraits(new AppUser(manager, "manager", AppUserRole.MANAGER)))
                .allSatisfy(i -> assertThat(i.portrait()).isNull());
        assertThat(counter.get()).isZero();
        assertThat(service.withPortraits(observer)).singleElement().satisfies(i -> {
            assertThat(i.appointmentId()).isEqualTo(room.toString());
            assertThat(i.portrait()).isEqualTo(pixels);
        });
        assertThat(counter.get()).isOne();
    }
}
