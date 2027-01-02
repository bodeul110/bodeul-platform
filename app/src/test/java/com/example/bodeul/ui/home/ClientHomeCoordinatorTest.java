package com.example.bodeul.ui.home;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.bodeul.domain.model.ClientSupportCategory;
import com.example.bodeul.domain.model.ClientSupportRequest;
import com.example.bodeul.domain.model.ClientSupportStatus;
import com.example.bodeul.domain.model.User;
import com.example.bodeul.domain.model.UserRole;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class ClientHomeCoordinatorTest {
    private static User user(UserRole role) {
        return new User("owner", role, "테스트 사용자", "test@example.com", "01000000000");
    }

    private static ClientSupportRequest ticket(String uid, UserRole role, ClientSupportStatus status, String reply) {
        return new ClientSupportRequest("target", uid, "테스트", role, "", ClientSupportCategory.RESERVATION,
                "문의 제목", "문의 내용", status, 100, reply, 200, "담당자", false, 0, 0, 0);
    }

    @Test public void opensOnlyAnAnsweredTicketForTheCurrentUserAndRole() {
        for (UserRole role : new UserRole[]{UserRole.PATIENT, UserRole.GUARDIAN}) {
            User owner = user(role);
            var rows = Arrays.asList(null, ticket("owner", role, ClientSupportStatus.ANSWERED, "확인했습니다."));
            assertTrue(ClientHomeCoordinator.hasAnswer(owner, "target", rows));
            assertFalse(ClientHomeCoordinator.hasAnswer(owner, "other", rows));
            assertFalse(ClientHomeCoordinator.hasAnswer(owner, "target", null));
            assertFalse(ClientHomeCoordinator.hasAnswer(owner, "target", Collections.singletonList(
                    ticket("other", role, ClientSupportStatus.ANSWERED, "확인했습니다."))));
            assertFalse(ClientHomeCoordinator.hasAnswer(owner, "target", Collections.singletonList(
                    ticket("owner", role, ClientSupportStatus.RECEIVED, "확인 중"))));
            assertFalse(ClientHomeCoordinator.hasAnswer(owner, "target", Collections.singletonList(
                    ticket("owner", role, ClientSupportStatus.ANSWERED, " "))));
        }
    }

    @Test public void roleChangeCannotReuseAnEarlierNotification() {
        var rows = Collections.singletonList(ticket("owner", UserRole.GUARDIAN, ClientSupportStatus.ANSWERED, "답변"));
        assertFalse(ClientHomeCoordinator.hasAnswer(user(UserRole.PATIENT), "target", rows));
        assertFalse(ClientHomeCoordinator.hasAnswer(user(UserRole.MANAGER), "target", rows));
        assertFalse(ClientHomeCoordinator.hasAnswer(user(UserRole.ADMIN), "target", rows));
    }
}
