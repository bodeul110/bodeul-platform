package com.example.bodeul.domain.model;

import static org.junit.Assert.*;
import com.example.bodeul.domain.model.AccountSignInInfo.Provider;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class AccountSignInInfoTest {
    @Test public void additionalProvidersRequirePasswordAccountAndIndependentAvailability() {
        var available = java.util.EnumSet.of(Provider.KAKAO, Provider.APPLE);
        var providers = Arrays.asList("password", "oidc.kakao", "apple.com");
        var linked = new AccountSignInInfo("u", "u@example.test", null, providers, null, available);
        available.clear();
        for (var option : new Provider[]{Provider.KAKAO, Provider.APPLE}) {
            assertTrue(linked.has(option));
            assertTrue(linked.canManage(option));
            assertFalse(new AccountSignInInfo("u", "u@example.test", providers, null).canManage(option));
            assertFalse(new AccountSignInInfo("kakao_1", "u@example.test", null, providers, "KAKAO",
                    java.util.EnumSet.of(option)).canManage(option));
            assertFalse(new AccountSignInInfo("u", "u@example.test", null, Collections.singleton("apple.com"), null,
                    java.util.EnumSet.of(option)).canManage(option));
        }
        assertFalse(linked.canManageGoogle());
        assertFalse(linked.canManage(Provider.EMAIL));
        assertFalse(linked.canManage(null));
    }

    @Test public void googleChangesRequireVerifiedPasswordAndMatchingGoogleIdentity() {
        var password = Collections.singleton("password");
        var eligible = new AccountSignInInfo("u", "user@example.test", null, password, null, true);
        assertTrue(eligible.canManageGoogle());
        assertTrue(eligible.canLinkGoogle("USER@example.test"));
        assertFalse(eligible.canLinkGoogle("other@example.test"));
        assertFalse(new AccountSignInInfo("u", "user@example.test", password, null).canManageGoogle());
        assertFalse(new AccountSignInInfo("u", "", "user@example.test", password, null, true).canManageGoogle());
        assertFalse(new AccountSignInInfo("kakao_1", "user@example.test", null, password, "KAKAO", true).canManageGoogle());
        assertFalse(new AccountSignInInfo("u", "user@example.test", null,
                Collections.singleton("google.com"), null, true).canManageGoogle());
        var linked = new AccountSignInInfo("u", "user@example.test", null,
                Arrays.asList("password", "google.com"), null, true);
        assertTrue(linked.canManageGoogle());
        assertFalse(linked.canLinkGoogle("user@example.test"));
    }

    @Test public void emailAddressAloneDoesNotEnablePasswordReset() {
        AccountSignInInfo info = new AccountSignInInfo("user", "user@gmail.com", null, "EMAIL");
        assertFalse(info.canResetPassword());
        assertEquals(Provider.UNKNOWN, info.getPrimaryProvider());
    }
    @Test public void passwordProviderRequiresEmailAndUid() {
        assertTrue(new AccountSignInInfo("u", "u@example.test", Arrays.asList("firebase", "password"), null).canResetPassword());
        assertFalse(new AccountSignInInfo("u", " ", Collections.singleton("password"), null).canResetPassword());
        assertFalse(new AccountSignInInfo(null, "u@example.test", Collections.singleton("password"), null).canResetPassword());
    }
    @Test public void googleAccountDoesNotHavePasswordUnlessActuallyLinked() {
        assertFalse(new AccountSignInInfo("u", "u@example.test", Collections.singleton("google.com"), null).canResetPassword());
        AccountSignInInfo linked = new AccountSignInInfo("u", "u@example.test", Arrays.asList("google.com", "password"), null);
        assertTrue(linked.canResetPassword());
        assertTrue(linked.has(Provider.GOOGLE));
        assertEquals(Provider.EMAIL, linked.getPrimaryProvider());
    }
    @Test public void customProviderRequiresMatchingServerUidAndMetadata() {
        assertTrue(new AccountSignInInfo("kakao_123", "u@example.test", null, "KAKAO").has(Provider.KAKAO));
        assertTrue(new AccountSignInInfo("naver_123", "u@example.test", null, "NAVER").has(Provider.NAVER));
        assertFalse(new AccountSignInInfo("google_123", "u@example.test", null, "KAKAO").has(Provider.KAKAO));
        assertFalse(new AccountSignInInfo("kakao_123", "u@example.test", null, "NAVER").has(Provider.NAVER));
        assertFalse(new AccountSignInInfo("kakao_123", "u@example.test", null, "KAKAO").canResetPassword());
    }
    @Test public void profileCannotPretendToBeGoogleOrAppleLink() {
        assertEquals(Provider.UNKNOWN, new AccountSignInInfo("u", "u@example.test", null, "GOOGLE").getPrimaryProvider());
        assertEquals(Provider.UNKNOWN, new AccountSignInInfo("u", "u@example.test", null, "APPLE").getPrimaryProvider());
    }
    @Test public void appleIsRecognizedWithoutEnablingPassword() {
        AccountSignInInfo info = new AccountSignInInfo("u", "relay@example.test", Collections.singleton("apple.com"), null);
        assertEquals(Provider.APPLE, info.getPrimaryProvider());
        assertFalse(info.canResetPassword());
    }
    @Test public void internalSocialEmailsAreNotContactOrResetAddresses() {
        for (String id : Arrays.asList("kakao_example", "naver_example")) {
            AccountSignInInfo info = new AccountSignInInfo(id, " " + id + "@BODEUL.LOCAL ",
                    Collections.singleton("password"), null);
            assertEquals("", info.getEmail());
            assertFalse(info.canResetPassword());
        }
    }
    @Test public void similarExternalEmailDomainIsNotHidden() {
        AccountSignInInfo info = new AccountSignInInfo("u", " User@bodeul.local.example ",
                Collections.singleton("password"), null);
        assertEquals("User@bodeul.local.example", info.getEmail());
        assertTrue(info.canResetPassword());
    }
    @Test public void internalAddressFromOwnProfileIsAlsoHidden() {
        for (String auth : Arrays.asList(null, "naver_example@bodeul.local")) {
            AccountSignInInfo info = new AccountSignInInfo("naver_example", auth, "naver_example@bodeul.local",
                    null, "NAVER");
            assertEquals("", info.getEmail());
            assertTrue(info.has(Provider.NAVER));
        }
    }
    @Test public void realProfileAddressIsDisplayOnlyWhenAuthAddressIsMissingOrInternal() {
        for (String auth : Arrays.asList(null, "kakao_example@bodeul.local")) {
            AccountSignInInfo info = new AccountSignInInfo("kakao_example", auth, "Contact@example.test",
                    Collections.singleton("password"), "KAKAO");
            assertEquals("Contact@example.test", info.getEmail());
            assertFalse(info.canResetPassword());
            assertFalse(info.matches("kakao_example", "Contact@example.test"));
        }
    }
    @Test public void realAuthAddressTakesPrecedenceOverProfileForDisplayAndReset() {
        AccountSignInInfo info = new AccountSignInInfo("kakao_example", "Auth@example.test", "Contact@example.test",
                Collections.singleton("password"), "KAKAO");
        assertEquals("Auth@example.test", info.getEmail());
        assertTrue(info.canResetPassword());
        assertTrue(info.matches("kakao_example", "auth@example.test"));
        assertFalse(info.matches("kakao_example", "Contact@example.test"));
    }
    @Test public void resetConfirmationMustMatchBothUidAndEmail() {
        AccountSignInInfo info = new AccountSignInInfo("u", " User@Example.test ", Collections.singleton("password"), null);
        assertTrue(info.matches("u", "user@example.test"));
        assertFalse(info.matches("other", "user@example.test"));
        assertFalse(info.matches("u", "old@example.test"));
    }
    @Test public void missingValuesRemainUnknownNotExampleAccount() {
        AccountSignInInfo info = new AccountSignInInfo(null, null, Arrays.asList("firebase", "unknown"), null);
        assertEquals("", info.getEmail());
        assertEquals(Provider.UNKNOWN, info.getPrimaryProvider());
        assertFalse(info.matches("", ""));
    }
}
