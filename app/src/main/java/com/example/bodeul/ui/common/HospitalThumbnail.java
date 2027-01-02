package com.example.bodeul.ui.common;

import android.widget.ImageView;

import com.example.bodeul.R;

public final class HospitalThumbnail {
    private HospitalThumbnail() {}

    public static void bind(ImageView image, String hospital) {
        image.setClipToOutline(true);
        // 원본 사진의 병원과 일치하지 않으면 다른 병원의 외관 대신 공통 병원 표식을 표시한다.
        int thumbnail = resource(hospital);
        image.setScaleType(thumbnail == R.drawable.ic_map_marker_hospital
                ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.CENTER_CROP);
        image.setImageResource(thumbnail);
    }

    public static int resource(String hospital) {
        return switch (hospital == null ? "" : hospital.replace(" ", "")) {
            case "서울아산병원" -> R.drawable.bodeul_hospital_asan;
            case "서울대학교병원" -> R.drawable.bodeul_final_history_hospital;
            case "고려대학교안암병원" -> R.drawable.bodeul_final_match_anam;
            case "강북성심병원" -> R.drawable.bodeul_final_match_gangbuk;
            case "성바오로병원" -> R.drawable.bodeul_final_match_paul;
            case "가천대학교병원" -> R.drawable.bodeul_final_match_gachon;
            default -> R.drawable.ic_map_marker_hospital;
        };
    }
}
