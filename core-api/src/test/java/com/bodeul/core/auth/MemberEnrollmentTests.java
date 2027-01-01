package com.bodeul.core.auth;

import java.util.Map;
import com.bodeul.core.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = MemberEnrollmentController.class,
        properties = {"bodeul.app-check.mode=off", "FIREBASE_PROJECT_ID=bodeul-dev"})
@ActiveProfiles({"database", "preview"})
@Import({SecurityConfig.class, ApiErrorWriter.class})
class MemberEnrollmentTests {
    private static final String PATH = MemberEnrollmentController.PATH;
    private static final String PROOF = "X-Firebase-AppCheck";
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean JdbcTemplate jdbc;
    @MockitoSpyBean MemberEnrollmentController enrollment;

    @Test
    void rejectsMissingOrWrongProofAndDuplicateBearer() throws Exception {
        when(appCheck.verify("web")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:web:test"));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:android:test"));
        mvc.perform(post(PATH).header("Authorization", "Bearer x")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header(PROOF, "web").header("Authorization", "Bearer x")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header(PROOF, "app")).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header(PROOF, "app").header("Authorization", "Bearer x", "Bearer y"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(jdbc);
    }

    @Test
    void onlyUsesServerProfileAndReturnsNoIdentity() throws Exception {
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("1:533563500316:android:test"));
        doReturn(new MemberEnrollmentController.ProfileData("self", "PATIENT", "환자", "test@example.org", "01000000000"))
                .when(enrollment).resolve("valid");
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq("self"), eq("PATIENT"),
                eq("환자"), eq("test@example.org"), eq("01000000000"))).thenReturn(true);
        mvc.perform(post(PATH).header(PROOF, "app").header("Authorization", "Bearer valid")
                        .contentType("application/json").content("{\"uid\":\"other\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string("{\"linked\":true}"));
    }

    @Test
    void importsOnlyExplicitPreviewSelectionsAndRequiresAllMandatoryTerms() {
        var email = "self@example.org";
        var terms = new java.util.HashMap<String, Object>(Map.of("version", "dev-preview-1",
                "privacy", true, "sensitive", true, "location", true, "service", true,
                "optionalCollection", true, "promotions", false));
        var doc = Map.<String, Object>of("name","회원","role","PATIENT","email",email,
                "phone","01000000000","signupConsent", terms);
        assertThat(MemberEnrollmentController.validated("uid", email, doc).choices())
                .isEqualTo(new MemberEnrollmentController.Choices(true, false));
        terms.put("promotions", "false");
        assertThat(MemberEnrollmentController.validated("uid", email, doc)).isNull();
        terms.put("promotions", true);
        terms.put("location", false);
        assertThat(MemberEnrollmentController.validated("uid", email, doc)).isNull();
        terms.put("version", "local-preview-1");
        assertThat(MemberEnrollmentController.validated("uid", email, doc).choices()).isNull();
    }

    @Test
    void requiresMatchingEmailAndNonAdminSignupRole() {
        var email = "self@example.org";
        for (String role : new String[]{"PATIENT", "GUARDIAN", "MANAGER"}) {
            var doc = Map.<String, Object>of("name", "회원", "email", email, "role", role, "phone", "010-0000-0000");
            assertThat(MemberEnrollmentController.validated("uid", email, doc).phone()).isEqualTo("01000000000");
            assertThat(MemberEnrollmentController.validated("uid", "other@example.org", doc)).isNull();
        }
        assertThat(MemberEnrollmentController.validated("uid", email, null)).isNull();
        assertThat(MemberEnrollmentController.validated("uid", email, Map.of("name","회원", "role","ADMIN","email",email,"phone","01000000000"))).isNull();
        assertThat(MemberEnrollmentController.validated("uid", email, Map.of("name","회원","role","PATIENT","email",email,"phone","123"))).isNull();
    }
}
