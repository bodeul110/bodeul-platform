package com.example.bodeul.domain.model;

/** 선택한 병원에서의 직선거리만 사용한다. 이동 경로나 휴대폰 위치가 아니다. */
public final class BookingPlace {
    public final String name;
    public final String address;
    public final double latitude;
    public final double longitude;
    public final int distanceMeters;
    public final boolean selectable;

    public static boolean hasCenter(BookingHospitalSelection hospital) {
        return hospital != null && hospital.isComplete()
                && inRange(hospital.getHospitalLatitude(), hospital.getHospitalLongitude());
    }

    private static boolean inRange(double lat, double lon) {
        return lat >= 33 && lat <= 39 && lon >= 124 && lon <= 132;
    }

    public BookingPlace(BookingHospitalSelection hospital, String name, String address,
            double latitude, double longitude, int radiusMeters) {
        if (!hasCenter(hospital) || !inRange(latitude, longitude) || name == null || name.trim().isEmpty()
                || radiusMeters < 1 || radiusMeters > 5000) throw new IllegalArgumentException();
        this.name = name.trim();
        this.address = address == null ? "" : address.trim();
        this.latitude = latitude;
        this.longitude = longitude;
        double y = Math.toRadians(latitude);
        double center = Math.toRadians(hospital.getHospitalLatitude());
        double dLon = Math.toRadians(longitude - hospital.getHospitalLongitude());
        double a = Math.pow(Math.sin((y - center) / 2), 2)
                + Math.cos(y) * Math.cos(center) * Math.pow(Math.sin(dLon / 2), 2);
        distanceMeters = (int) Math.ceil(12_742_000 * Math.asin(Math.sqrt(Math.min(1, a))));
        selectable = distanceMeters <= radiusMeters;
    }

    public String label() {
        return address.isEmpty() || name.equals(address) ? name : name + " (" + address + ")";
    }
}
