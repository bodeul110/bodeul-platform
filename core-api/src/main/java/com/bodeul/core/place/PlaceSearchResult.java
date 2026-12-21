package com.bodeul.core.place;

public record PlaceSearchResult(String name, double latitude, double longitude, String address) {
    public PlaceSearchResult(String name, double latitude, double longitude) {
        this(name, latitude, longitude, null);
    }
}
