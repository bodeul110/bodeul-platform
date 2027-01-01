package com.example.bodeul.ui.manager;

import com.example.bodeul.data.map.KakaoLocalPlaceSearchClient.KeywordCallback;
import com.example.bodeul.data.map.KakaoPlaceCoordinate;
import com.example.bodeul.ui.booking.MatchHospitalMap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 한 매칭 화면에서만 공개 병원 위치를 공유한다. 검색과 콜백은 메인 스레드에서 받는다. */
final class ManagerMatchPlaces {
    interface Search {
        void search(String name, KeywordCallback callback);
    }

    private final Search search;
    private final Map<String, KakaoPlaceCoordinate> places = new HashMap<>();
    private final Set<String> failed = new HashSet<>();
    private final Map<String, List<Consumer<KakaoPlaceCoordinate>>> pending = new HashMap<>();

    ManagerMatchPlaces(Search search) {
        this.search = search;
    }

    void clear() {
        places.clear();
        failed.clear();
        pending.clear();
    }

    boolean failed(String hospital) {
        return failed.contains(hospital);
    }

    boolean checked(String hospital) {
        return places.containsKey(hospital);
    }

    String region(String hospital) {
        KakaoPlaceCoordinate place = places.get(hospital);
        return place == null ? "" : district(place.getAddress());
    }

    static String district(String address) {
        String[] parts = address.trim().split("\\s+", 3);
        if (parts.length < 2) return "";
        String province = switch (parts[0]) {
            case "서울특별시" -> "서울";
            case "부산광역시", "대구광역시", "인천광역시", "광주광역시", "대전광역시", "울산광역시" ->
                    parts[0].substring(0, 2);
            case "세종특별자치시" -> "세종";
            case "경기도", "강원도", "강원특별자치도", "제주특별자치도", "제주도" -> parts[0].substring(0, 2);
            case "충청북도" -> "충북";
            case "충청남도" -> "충남";
            case "전북특별자치도", "전라북도" -> "전북";
            case "전라남도" -> "전남";
            case "경상북도" -> "경북";
            case "경상남도" -> "경남";
            case "서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기", "강원",
                    "충북", "충남", "전북", "전남", "경북", "경남", "제주" -> parts[0];
            default -> "";
        };
        if (province.isEmpty() || "세종".equals(province)) return province;
        return parts[1].matches("[가-힣]+[시군구]") ? province + " " + parts[1] : "";
    }

    boolean matches(String hospital, String selection) {
        if (selection == null) return true;
        // 미조회·통신 오류는 검색은 끝났지만 주소가 모호한 병원과 구분한다.
        if (!checked(hospital)) return false;
        String area = region(hospital);
        return area.equals(selection) || area.startsWith(selection + " ");
    }

    void resolve(String hospital, Consumer<KakaoPlaceCoordinate> done) {
        if (checked(hospital)) {
            done.accept(places.get(hospital));
            return;
        }
        List<Consumer<KakaoPlaceCoordinate>> listeners = pending.computeIfAbsent(hospital, ignored -> new ArrayList<>());
        listeners.add(done);
        if (listeners.size() != 1) return;
        search.search(hospital, new KeywordCallback() {
            @Override public void onSuccess(List<KakaoPlaceCoordinate> results) {
                finish(MatchHospitalMap.exact(hospital, results), true);
            }
            @Override public void onError(String message) {
                finish(null, false);
            }
            private void finish(KakaoPlaceCoordinate place, boolean cache) {
                if (pending.get(hospital) != listeners) return;
                pending.remove(hospital);
                if (cache) {
                    places.put(hospital, place);
                    failed.remove(hospital);
                } else failed.add(hospital);
                for (Consumer<KakaoPlaceCoordinate> callback : listeners) callback.accept(place);
            }
        });
    }
}
