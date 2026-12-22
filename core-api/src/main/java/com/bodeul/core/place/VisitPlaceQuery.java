package com.bodeul.core.place;

import java.util.regex.Pattern;

record VisitPlaceQuery(String kind, Double hospitalLatitude, Double hospitalLongitude, String query) {
    static final int RADIUS_METERS = 5_000;
    private static final Pattern STREET_NUMBER = Pattern.compile("(?:로|길|동|리|가|읍|면)\\s*\\d");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cf}]");

    VisitPlaceQuery validated() {
        if (hospitalLatitude == null || hospitalLongitude == null
                || !Double.isFinite(hospitalLatitude) || !Double.isFinite(hospitalLongitude)
                || hospitalLatitude < 33 || hospitalLatitude > 39
                || hospitalLongitude < 124 || hospitalLongitude > 132) {
            throw PlaceSearchException.invalidRequest("병원 위치를 다시 확인해 주세요.");
        }
        if ("MEETING".equals(kind)) {
            if (query == null || query.isBlank() || query.length() > 100 || CONTROL.matcher(query).find()) {
                throw PlaceSearchException.invalidRequest("100자 이내의 장소명이나 주소를 입력해 주세요.");
            }
            return new VisitPlaceQuery(kind, hospitalLatitude, hospitalLongitude, query.strip());
        }
        if ((!"STATION".equals(kind) && !"PHARMACY".equals(kind)) || query != null) {
            throw PlaceSearchException.invalidRequest("장소 검색 조건을 다시 확인해 주세요.");
        }
        return this;
    }

    boolean isAddress() {
        return query != null && STREET_NUMBER.matcher(query).find();
    }

    @Override public String toString() {
        return "VisitPlaceQuery";
    }
}
