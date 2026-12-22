package com.bodeul.core.place;

import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;

import javax.net.ssl.SSLHandshakeException;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(OutputCaptureExtension.class)
class KakaoLocalClientTests {

    private KakaoLocalClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        KakaoLocalProperties properties = new KakaoLocalProperties();
        properties.setRestApiKey("test-rest-api-key");

        RestClient.Builder builder = RestClient.builder().baseUrl("https://dapi.kakao.com");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new KakaoLocalClient(builder.build(), properties, new ObjectMapper());
    }

    @Test
    void mapsKakaoKeywordResponseWithoutExposingProviderPayload() {
        server.expect(requestTo("https://dapi.kakao.com/v2/local/search/keyword.json?query=%EC%84%9C%EC%9A%B8%EB%8C%80%EB%B3%91%EC%9B%90&category_group_code=HP8&size=15"))
                .andExpect(queryParam("category_group_code", "HP8"))
                .andExpect(queryParam("size", "15"))
                .andExpect(header("Authorization", "KakaoAK test-rest-api-key"))
                .andRespond(withSuccess("""
                        {
                          "documents": [
                            {"place_name":"서울대학교병원","y":"37.5796","x":"126.9990","address_name":"지번",
                             "road_address_name":"서울 종로구 검증로 1","phone":"비공개"},
                            {"place_name":"지번만 있는 병원","y":"37.3","x":"127.1","address_name":"경기 성남시 합성동 1"},
                            {"place_name":"무효 좌표","y":"NaN","x":"127.1"},
                            {"place_name":"좌표 오류","y":"unknown","x":"126.9"}
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.search("서울대병원", PlaceSearchCategory.HOSPITAL))
                .containsExactly(new PlaceSearchResult("서울대학교병원", 37.5796d, 126.9990d, "서울 종로구 검증로 1"),
                        new PlaceSearchResult("지번만 있는 병원", 37.3d, 127.1d, "경기 성남시 합성동 1"));
        server.verify();
    }

    @Test
    void nearbyVisitsUseOnlyPublicCategoriesAndTheHospitalCenter() {
        String root = "https://dapi.kakao.com/v2/local/search/category.json?x=127.0&y=37.5&category_group_code=";
        String params = "&radius=5000&sort=distance&size=3";
        for (String code : java.util.List.of("SW8", "PM9")) {
            server.expect(requestTo(root + code + params))
                    .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));
        }
        client.visit(new VisitPlaceQuery("STATION", 37.5, 127.0, null));
        client.visit(new VisitPlaceQuery("PHARMACY", 37.5, 127.0, null));
        server.verify();
    }

    @Test
    void escapesUserTextAndSeparatesAddressResponsesFromKeywords() {
        String root = "https://dapi.kakao.com/v2/local/search/";
        String encoded = "a%26b%2B%3Fx%3D1%7Bz%7D";
        String response = """
                {"documents":[{"address_name":"도로명 10","x":"127.0","y":"37.5"},
                              {"address_name":"좌표 없음","y":"37.5"}]}
                """;
        server.expect(requestTo(root + "keyword.json?x=127.0&y=37.5&query=" + encoded + "&size=8"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        server.expect(requestTo(root + "address.json?query=" + encoded + "&size=3"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        var query = new VisitPlaceQuery("MEETING", 37.5, 127.0, "a&b+?x=1{z}");
        assertThat(client.visit(query)).isEmpty();
        assertThat(client.address(query.query())).containsExactly(
                new PlaceSearchResult("도로명 10", 37.5, 127.0, "도로명 10"));
        server.verify();
    }

    @Test
    void mapsProviderQuotaResponseWithoutReturningRawBody() {
        server.expect(requestTo("https://dapi.kakao.com/v2/local/search/keyword.json?query=%EC%95%BD%EA%B5%AD&category_group_code=PM9&size=15"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("provider quota detail")
                        .contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.search("약국", PlaceSearchCategory.PHARMACY))
                .isInstanceOfSatisfying(
                        KakaoLocalClient.KakaoLocalClientException.class,
                        exception -> assertThat(exception.failure())
                                .isEqualTo(KakaoLocalClient.Failure.QUOTA_EXCEEDED));
        server.verify();
    }

    @Test
    void retriesOnlyConnectionTimeoutOnceAndKeepsLogFreeOfUserInput(CapturedOutput output) {
        server.expect(queryParam("query", "private-example"))
                .andRespond(request -> { throw new HttpConnectTimeoutException("private-network-detail"); });
        server.expect(queryParam("query", "private-example"))
                .andRespond(withSuccess("{\"documents\":[]}", MediaType.APPLICATION_JSON));

        assertThat(client.search("private-example", PlaceSearchCategory.PHARMACY)).isEmpty();
        server.verify();
        assertThat(output.getOut()).contains("유형=CONNECT_TIMEOUT", "시도=1")
                .doesNotContain("private-example", "private-network-detail", "test-rest-api-key", "dapi.kakao.com");
    }

    @Test
    void stopsAfterSecondConnectionTimeout(CapturedOutput output) {
        server.expect(ExpectedCount.times(2), queryParam("query", "station"))
                .andRespond(request -> { throw new HttpConnectTimeoutException("timeout"); });
        assertUnavailable("station");
        server.verify();
        assertThat(output.getOut()).contains("시도=2").doesNotContain("시도=3");
    }

    @Test
    void doesNotRepeatReadsHandshakeFailuresOrHttpResponses(CapturedOutput output) {
        server.expect(queryParam("query", "slow"))
                .andRespond(request -> { throw new HttpTimeoutException("slow"); });
        server.expect(queryParam("query", "response"))
                .andRespond(request -> { throw new SocketTimeoutException("read"); });
        server.expect(queryParam("query", "dns"))
                .andRespond(request -> { throw new UnknownHostException("name"); });
        server.expect(queryParam("query", "tls"))
                .andRespond(request -> { throw new SSLHandshakeException("tls"); });
        server.expect(queryParam("query", "server"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(queryParam("query", "unauthorized"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        for (String query : new String[]{"slow", "response", "dns", "tls", "server"}) {
            assertUnavailable(query);
        }
        assertThatThrownBy(() -> client.search("unauthorized", PlaceSearchCategory.PHARMACY))
                .isInstanceOfSatisfying(KakaoLocalClient.KakaoLocalClientException.class,
                        ex -> assertThat(ex.failure()).isEqualTo(KakaoLocalClient.Failure.INVALID_CREDENTIALS));
        server.verify();
        assertThat(output.getOut()).contains("유형=RESPONSE_TIMEOUT", "유형=DNS", "유형=TLS").doesNotContain("시도=2");
    }

    private void assertUnavailable(String query) {
        assertThatThrownBy(() -> client.search(query, PlaceSearchCategory.PHARMACY))
                .isInstanceOfSatisfying(KakaoLocalClient.KakaoLocalClientException.class,
                        ex -> assertThat(ex.failure()).isEqualTo(KakaoLocalClient.Failure.UNAVAILABLE));
    }
}
