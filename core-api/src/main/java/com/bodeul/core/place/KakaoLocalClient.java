package com.bodeul.core.place;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import javax.net.ssl.SSLException;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

@Component
public class KakaoLocalClient {

    private static final Logger log = LoggerFactory.getLogger(KakaoLocalClient.class);
    private static final int RESULT_SIZE = 15;

    private final RestClient restClient;
    private final KakaoLocalProperties properties;
    private final ObjectMapper objectMapper;

    public KakaoLocalClient(
            @Qualifier("kakaoLocalRestClient") RestClient restClient,
            KakaoLocalProperties properties,
            ObjectMapper objectMapper) {
        this.restClient = restClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public List<PlaceSearchResult> search(String query, PlaceSearchCategory category) {
        return request(uri -> uri.path("/v2/local/search/keyword.json")
                .queryParam("query", "{q}").queryParam("category_group_code", category.kakaoCategoryCode())
                .queryParam("size", RESULT_SIZE).build(query), false);
    }

    List<PlaceSearchResult> visit(VisitPlaceQuery visit) {
        return request(uri -> {
            boolean meeting = "MEETING".equals(visit.kind());
            uri.path(meeting ? "/v2/local/search/keyword.json" : "/v2/local/search/category.json")
                    .queryParam("x", visit.hospitalLongitude()).queryParam("y", visit.hospitalLatitude());
            if (meeting) {
                // 반경 밖의 검색 결과도 돌려주어 거리가 먼 이유를 화면에서 안내한다.
                return uri.queryParam("query", "{q}").queryParam("size", 8).build(visit.query());
            }
            return uri.queryParam("category_group_code", "STATION".equals(visit.kind()) ? "SW8" : "PM9")
                    .queryParam("radius", VisitPlaceQuery.RADIUS_METERS).queryParam("sort", "distance")
                    .queryParam("size", 3).build();
        }, false);
    }

    List<PlaceSearchResult> address(String query) {
        return request(uri -> uri.path("/v2/local/search/address.json")
                .queryParam("query", "{q}").queryParam("size", 3).build(query), true);
    }

    private List<PlaceSearchResult> request(Function<UriBuilder, URI> uri, boolean addressOnly) {
        String apiKey = properties.getRestApiKey() == null ? "" : properties.getRestApiKey().trim();
        if (apiKey.isEmpty()) {
            throw new KakaoLocalClientException(Failure.NOT_CONFIGURED);
        }

        for (int attempt = 1; ; attempt++) {
            try {
                return restClient.get()
                        .uri(uri)
                        .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + apiKey)
                        .accept(MediaType.APPLICATION_JSON)
                        .exchange((request, response) -> readResponse(response.getStatusCode().value(),
                                response.getBody(), addressOnly));
            } catch (ResourceAccessException exception) {
                ConnectionIssue issue = ConnectionIssue.classify(exception);
                // 원인 예외에는 검색어나 주소가 포함될 수 있어 고정 분류만 남긴다.
                log.warn("카카오 장소 검색 연결 실패: 유형={}, 시도={}", issue, attempt);
                if (attempt == 1 && issue == ConnectionIssue.CONNECT_TIMEOUT
                        && !Thread.currentThread().isInterrupted()) {
                    continue;
                }
                throw new KakaoLocalClientException(Failure.UNAVAILABLE);
            } catch (KakaoLocalClientException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new KakaoLocalClientException(Failure.INVALID_RESPONSE);
            }
        }
    }

    private enum ConnectionIssue {
        CONNECT_TIMEOUT, RESPONSE_TIMEOUT, DNS, TLS, CONNECT, IO;

        static ConnectionIssue classify(ResourceAccessException exception) {
            for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof HttpConnectTimeoutException) return CONNECT_TIMEOUT;
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) return RESPONSE_TIMEOUT;
                if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) return DNS;
                if (cause instanceof SSLException) return TLS;
            }
            return exception.getCause() instanceof ConnectException ? CONNECT : IO;
        }
    }

    private List<PlaceSearchResult> readResponse(int statusCode, java.io.InputStream body,
            boolean addressOnly) throws IOException {
        if (statusCode == 429) {
            throw new KakaoLocalClientException(Failure.QUOTA_EXCEEDED);
        }
        if (statusCode == 401 || statusCode == 403) {
            throw new KakaoLocalClientException(Failure.INVALID_CREDENTIALS);
        }
        if (statusCode == 400) {
            throw new KakaoLocalClientException(Failure.REQUEST_REJECTED);
        }
        if (statusCode < 200 || statusCode >= 300) {
            throw new KakaoLocalClientException(Failure.UNAVAILABLE);
        }

        KakaoSearchResponse response = objectMapper.readValue(body, KakaoSearchResponse.class);
        if (response.documents() == null) {
            return Collections.emptyList();
        }
        return response.documents().stream()
                .map(doc -> toPlaceSearchResult(doc, addressOnly))
                .filter(Objects::nonNull)
                .toList();
    }

    private PlaceSearchResult toPlaceSearchResult(KakaoDocument document, boolean addressOnly) {
        if (document == null || document.latitude() == null || document.longitude() == null) return null;
        String name = addressOnly ? document.address() : document.placeName();
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            double latitude = Double.parseDouble(document.latitude());
            double longitude = Double.parseDouble(document.longitude());
            if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                    || latitude < -90d || latitude > 90d || longitude < -180d || longitude > 180d) {
                return null;
            }
            String address = document.roadAddress();
            if (address == null || address.isBlank()) address = document.address();
            return new PlaceSearchResult(name.trim(), latitude, longitude,
                    address == null || address.isBlank() ? null : address.strip());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    enum Failure {
        NOT_CONFIGURED,
        INVALID_CREDENTIALS,
        QUOTA_EXCEEDED,
        REQUEST_REJECTED,
        UNAVAILABLE,
        INVALID_RESPONSE
    }

    static final class KakaoLocalClientException extends RuntimeException {
        private final Failure failure;

        KakaoLocalClientException(Failure failure) {
            this.failure = failure;
        }

        Failure failure() {
            return failure;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record KakaoSearchResponse(List<KakaoDocument> documents) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record KakaoDocument(
            @JsonProperty("place_name") String placeName,
            @JsonProperty("road_address_name") String roadAddress,
            @JsonProperty("address_name") String address,
            @JsonProperty("y") String latitude,
            @JsonProperty("x") String longitude) {
    }
}
