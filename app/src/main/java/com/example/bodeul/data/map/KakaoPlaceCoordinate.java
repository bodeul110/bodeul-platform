package com.example.bodeul.data.map;

/**
 * 카카오 로컬 검색으로 확인한 실제 좌표 한 건을 담는다.
 */
public final class KakaoPlaceCoordinate {
    private final String name;
    private final double latitude;
    private final double longitude;
    private final String address;

    public KakaoPlaceCoordinate(String name, double latitude, double longitude) {
        this(name, latitude, longitude, "");
    }

    public KakaoPlaceCoordinate(String name, double latitude, double longitude, String address) {
        this.name = name;
        this.address = address == null ? "" : address.trim();
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }
}
