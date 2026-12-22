package com.bodeul.core.place;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.bodeul.core.auth.AppCheckTokenVerifier;
import com.bodeul.core.auth.AppUserRepository;
import com.bodeul.core.auth.AppUserRole;
import com.bodeul.core.auth.FirebaseTokenVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "bodeul.app-check.mode=observe")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class VisitPlaceApiTests {
    private static final String PATH = "/api/places/visit";
    private static final String QUERY = """
            {"kind":"MEETING","hospitalLatitude":37.5,"hospitalLongitude":127.0,"query":" 예시로 10 "}
            """;
    @Autowired MockMvc mvc;
    @MockitoBean FirebaseTokenVerifier auth;
    @MockitoBean AppCheckTokenVerifier appCheck;
    @MockitoBean AppUserRepository users;
    @MockitoBean KakaoLocalClient kakao;

    @BeforeEach
    void setUp() throws Exception {
        var user = new AppUserRepository.AppUser(UUID.randomUUID(), "patient", AppUserRole.PATIENT);
        when(auth.verify("valid")).thenReturn(new FirebaseTokenVerifier.VerifiedToken(user.firebaseUid()));
        when(users.findByFirebaseUid(user.firebaseUid())).thenReturn(Optional.of(user));
        when(appCheck.verify("app")).thenReturn(new AppCheckTokenVerifier.VerifiedToken("test-app"));
    }

    @Test
    void requiresLoginAndVerifiedAppEvenInObserveMode() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(QUERY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).header("Authorization", "Bearer valid")
                        .contentType(MediaType.APPLICATION_JSON).content(QUERY))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("missing_app_check"));
        verifyNoInteractions(kakao);
    }

    @Test
    void queryStaysOutOfResponseAndSharedCacheAndProviderResultsKeepOrder() throws Exception {
        var query = new VisitPlaceQuery("MEETING", 37.5, 127.0, "예시로 10");
        var first = new PlaceSearchResult("광장", 37.6, 127.1, "표시 주소");
        var second = new PlaceSearchResult("도로명", 37.5, 127.0, "도로명");
        when(kakao.visit(query)).thenReturn(List.of(first));
        when(kakao.address(query.query())).thenReturn(List.of(first, second));
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(PATH).header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app")
                            .contentType(MediaType.APPLICATION_JSON).content(QUERY))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.radiusMeters").value(5000)).andExpect(jsonPath("$.query").doesNotExist())
                    .andExpect(jsonPath("$.places.length()").value(2))
                    .andExpect(jsonPath("$.places[0].name").value("광장"))
                    .andExpect(jsonPath("$.places[1].address").value("도로명"));
        }
        verify(kakao, times(2)).visit(query);
        verify(kakao, times(2)).address(query.query());
    }

    @Test
    void invalidRequestsDoNotCallProvider() throws Exception {
        for (String body : List.of("{", QUERY.replace("37.5", "\"알 수 없는 값\""),
                QUERY.replace("37.5", "0"), QUERY.replace("127.0", "null"),
                QUERY.replace("MEETING", "STATION"), QUERY.replace("MEETING", "UNKNOWN"),
                QUERY.replace("예시로 10", " "), QUERY.replace("예시로 10", "가".repeat(101)))) {
            mvc.perform(post(PATH).header("Authorization", "Bearer valid").header("X-Firebase-AppCheck", "app")
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.error").value("invalid_place_search_request"))
                    .andExpect(jsonPath("$.query").doesNotExist());
        }
        verifyNoInteractions(kakao);
    }
}
