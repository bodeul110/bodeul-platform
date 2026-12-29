package com.bodeul.core.auth;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.MGF1ParameterSpec;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.UserInfo;
import com.google.firebase.auth.UserRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailRecoveryServiceTests {
    private final KeyPair keys = deviceKeys();
    private final RecoveryDevice device = RecoveryDevice.parse(Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));

    static KeyPair deviceKeys() {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception unavailable) {
            throw new AssertionError(unavailable);
        }
    }

    private static final String EMAIL = "sample@example.org";
    private final EmailRecoveryRepository db = mock(EmailRecoveryRepository.class);
    private final FirebaseRecoveryAccount accounts = mock(FirebaseRecoveryAccount.class);
    private final ResendRecoveryMail mail = mock(ResendRecoveryMail.class);
    private final EmailRecoveryService service = new EmailRecoveryService(db, accounts, mail, new byte[32], Runnable::run);

    @Test
    void mailContainsSixDigitsAndDatabaseReceivesOnlyTagsBoundToRequest() throws Exception {
        when(db.reserve(any(), any())).thenReturn(true);
        when(accounts.eligibleUid(EMAIL)).thenReturn(Optional.of("user"));
        when(accounts.resetAction(EMAIL)).thenReturn("reset-action");
        when(mail.send(eq(EMAIL), any(), any())).thenReturn(true);
        Map<String, String> issued = service.request(EMAIL, device);
        assertThat(issued).containsOnlyKeys("session");
        UUID id = UUID.fromString(issued.get("session"));
        var digits = ArgumentCaptor.forClass(String.class);
        var address = ArgumentCaptor.forClass(byte[].class);
        var code = ArgumentCaptor.forClass(byte[].class);
        var account = ArgumentCaptor.forClass(byte[].class);
        verify(mail).send(eq(EMAIL), digits.capture(), eq(id));
        assertThat(digits.getValue()).matches("[0-9]{6}");
        verify(db).reserve(eq(id), address.capture());
        verify(db).activate(eq(id), code.capture(), account.capture());
        assertThat(code.getValue()).hasSize(32);
        assertThat(account.getValue()).hasSize(32);
        assertThat(address.getValue()).hasSize(32);
        verify(accounts, never()).resetAction(any());
        when(db.consume(eq(id), eq(address.getValue()), eq(code.getValue())))
                .thenReturn(HexFormat.of().formatHex(account.getValue()));
        RecoveryDevice other = RecoveryDevice.parse(Base64.getEncoder().encodeToString(deviceKeys().getPublic().getEncoded()));
        when(db.consume(eq(id), eq(address.getValue()), org.mockito.AdditionalMatchers.not(eq(code.getValue())))).thenReturn("wrong");
        assertThat(service.verify(EMAIL, id, digits.getValue(), other)).containsEntry("error", "wrong");
        verify(accounts, never()).resetAction(any());
        var sealed = service.verify(EMAIL, id, digits.getValue(), device);
        assertThat(sealed).containsOnlyKeys("sealedAction");
        var cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.DECRYPT_MODE, keys.getPrivate(), new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] decoded = cipher.doFinal(Base64.getDecoder().decode(sealed.get("sealedAction")));
        assertThat(new String(decoded, StandardCharsets.UTF_8)).isEqualTo("reset-action");
        when(accounts.eligibleUid(EMAIL)).thenReturn(Optional.of("user"), Optional.of("changed"));
        assertThat(service.verify(EMAIL, id, digits.getValue(), device)).containsEntry("error", "expired");
        assertThat(service.verify(EMAIL, id, digits.getValue(), device)).containsEntry("error", "expired");
        verify(accounts, times(2)).resetAction(EMAIL);
    }

    @Test
    void unknownAddressReturnsOpaqueSessionWithoutSending() throws Exception {
        when(db.reserve(any(), any())).thenReturn(true);
        when(accounts.eligibleUid(any())).thenReturn(Optional.empty());
        assertThat(service.request(EMAIL, device)).containsOnlyKeys("session");
        verifyNoInteractions(mail);
        verify(db, never()).activate(any(), any(), any());
    }

    @Test
    void failedDeliveryCannotActivateACode() throws Exception {
        when(db.reserve(any(), any())).thenReturn(true);
        when(accounts.eligibleUid(EMAIL)).thenReturn(Optional.of("user"));
        when(mail.send(any(), any(), any())).thenReturn(false);
        assertThat(service.request(EMAIL, device)).containsOnlyKeys("session");
        verify(db, never()).activate(any(), any(), any());
    }

    @Test
    void limitAndWrongOrExpiredCodeNeverContactFirebase() {
        assertThat(service.request(EMAIL, device)).containsEntry("error", "limited");
        when(db.consume(any(), any(), any())).thenReturn("wrong", "expired");
        assertThat(service.verify(EMAIL, UUID.randomUUID(), "010101", device)).containsEntry("error", "wrong");
        assertThat(service.verify(EMAIL, UUID.randomUUID(), "010101", device)).containsEntry("error", "expired");
        verifyNoInteractions(accounts, mail);
    }

    @Test
    void onlyActivePasswordAccountsWithAnAppRoleCanReset() throws Exception {
        var auth = mock(FirebaseAuth.class);
        var users = mock(AppUserRepository.class);
        var directory = new FirebaseRecoveryAccount(auth, users);
        var user = mock(UserRecord.class);
        var provider = mock(UserInfo.class);
        when(auth.getUserByEmail(EMAIL)).thenReturn(user);
        when(user.getUid()).thenReturn("uid");
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getProviderData()).thenReturn(new UserInfo[]{provider});
        when(provider.getProviderId()).thenReturn("google.com");
        assertThat(directory.eligibleUid(EMAIL)).isEmpty();
        when(provider.getProviderId()).thenReturn("password");
        assertThat(directory.eligibleUid(EMAIL)).isEmpty();
        for (var role : AppUserRole.values()) {
            when(users.findByFirebaseUid("uid")).thenReturn(Optional.of(new AppUserRepository.AppUser(UUID.randomUUID(), "uid", role)));
            assertThat(directory.eligibleUid(EMAIL).isPresent()).isEqualTo(role != AppUserRole.ADMIN);
        }
        when(user.isDisabled()).thenReturn(true);
        assertThat(directory.eligibleUid(EMAIL)).isEmpty();
        when(auth.generatePasswordResetLink(EMAIL)).thenReturn(
                "https://example.org/action?mode=resetPassword&oobCode=opaque&lang=ko",
                "https://example.org/action?mode=verifyEmail&oobCode=opaque");
        assertThat(directory.resetAction(EMAIL)).isEqualTo("opaque");
        assertThatThrownBy(() -> directory.resetAction(EMAIL)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void resendUsesFixedDestinationAndIdempotencyKeyAndRequiresCredentials() throws Exception {
        var json = new ObjectMapper();
        assertThatThrownBy(() -> new ResendRecoveryMail("", json)).isInstanceOf(IllegalArgumentException.class);
        var sender = new ResendRecoveryMail("re_" + UUID.randomUUID(), json);
        UUID id = UUID.randomUUID();
        var message = sender.message(EMAIL, "001234", id);
        assertThat(message.uri().toString()).isEqualTo("https://api.resend.com/emails");
        assertThat(message.method()).isEqualTo("POST");
        assertThat(message.headers().firstValue("Idempotency-Key")).contains("recovery/" + id);
        assertThat(message.headers().firstValue("Authorization")).isPresent();
        assertThatThrownBy(() -> new EmailRecoveryService(db, accounts, mail, new byte[16], Runnable::run))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
