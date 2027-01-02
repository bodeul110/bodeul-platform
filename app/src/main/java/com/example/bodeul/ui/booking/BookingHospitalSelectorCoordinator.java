package com.example.bodeul.ui.booking;

import com.example.bodeul.data.BookingRepository;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.domain.model.BookingHospitalOption;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;

/**
 * 병원 선택 화면에 필요한 저장소 조회와 화면용 목록 조합을 맡는다.
 */
public final class BookingHospitalSelectorCoordinator {
    public record SearchResult(List<BookingHospitalOption> options, boolean externalFailed) {}

    public interface PlaceSearch {
        boolean isConfigured();
        void search(String query, KakaoLocalPlaceSearchClient.KeywordCallback callback);
    }
    private final BookingRepository bookingRepository;

    public BookingHospitalSelectorCoordinator(BookingRepository bookingRepository) {
        this.bookingRepository = bookingRepository;
    }

    public void loadCatalog(RepositoryCallback<BookingHospitalCatalog> callback) {
        bookingRepository.getHospitalOptions(new RepositoryCallback<List<BookingHospitalOption>>() {
            @Override
            public void onSuccess(List<BookingHospitalOption> result) {
                List<BookingHospitalOption> safeResult = result == null ? Collections.emptyList() : result;
                callback.onSuccess(new BookingHospitalCatalog(safeResult));
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    public void searchOptions(
            String query,
            BookingHospitalCatalog catalog,
            PlaceSearch kakaoClient,
            Consumer<SearchResult> callback
    ) {
        if (query == null || query.trim().isEmpty()) {
            callback.accept(new SearchResult(catalog.filter(query), false));
            return;
        }

        List<BookingHospitalOption> localResults = catalog.filter(query);

        if (!kakaoClient.isConfigured()) {
            callback.accept(new SearchResult(localResults, false));
            return;
        }

        kakaoClient.search(query, new KakaoLocalPlaceSearchClient.KeywordCallback() {
            @Override
            public void onSuccess(List<KakaoPlaceCoordinate> results) {
                if (results == null || results.isEmpty()) {
                    callback.accept(new SearchResult(localResults, false));
                    return;
                }

                List<BookingHospitalOption> combined = new ArrayList<>();
                Set<String> seen = new HashSet<>();

                for (KakaoPlaceCoordinate kakao : results) {
                    String name = kakao.getName();
                    seen.add(name);

                    List<BookingHospitalOption> matchingLocal = catalog.filter(name);
                    List<String> departments = Collections.emptyList();
                    for (BookingHospitalOption local : matchingLocal) {
                        if (local.getHospitalName().equals(name)) {
                            departments = local.getDepartmentNames();
                            break;
                        }
                    }

                    combined.add(new BookingHospitalOption(name, departments, kakao.getLatitude(), kakao.getLongitude(), kakao.getAddress()));
                }

                for (BookingHospitalOption local : localResults) {
                    if (!seen.contains(local.getHospitalName())) {
                        combined.add(local);
                    }
                }

                callback.accept(new SearchResult(combined, false));
            }

            @Override
            public void onError(String message) {
                // 기본 목록은 그대로 선택할 수 있지만 외부 검색 0건과는 구분한다.
                callback.accept(new SearchResult(localResults, true));
            }
        });
    }
}
