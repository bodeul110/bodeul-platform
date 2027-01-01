package com.example.bodeul.data.coreapi;

import com.example.bodeul.domain.model.BookingCareDetails;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 목록·보호자 응답과 구분해, 추가 정보가 있는 예약의 상세에서만 사용한다. */
final class BookingCareJson {
    private BookingCareJson() {}

    static JSONObject encode(BookingCareDetails details) throws JSONException {
        if (!details.valid()) throw invalid();
        return new JSONObject()
                .put("sex", details.sex())
                .put("age", details.age())
                .put("heightCm", details.heightCm())
                .put("weightKg", details.weightKg())
                .put("questions", new JSONArray(details.questions()))
                .put("emergencyPhone", details.emergencyPhone());
    }

    static BookingCareDetails read(JSONObject response) throws JSONException {
        if (response.isNull("careDetails")) return null;
        JSONObject body = response.getJSONObject("careDetails");
        if (!(body.opt("sex") instanceof String sex)
                || !(body.opt("age") instanceof Integer age)
                || !(body.opt("heightCm") instanceof Integer height)
                || !(body.opt("weightKg") instanceof Integer weight)
                || !(body.opt("emergencyPhone") instanceof String phone)
                || !(body.opt("questions") instanceof JSONArray entries)
                || entries.length() > BookingCareDetails.MAX_QUESTIONS) throw invalid();
        List<String> questions = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            if (!(entries.get(i) instanceof String question)) throw invalid();
            questions.add(question);
        }
        BookingCareDetails details = new BookingCareDetails(sex, age, height, weight, questions, phone);
        if (!details.valid()) throw invalid();
        return details;
    }

    static void verifySaved(JSONObject response, BookingCareDetails sent) throws JSONException {
        if (sent != null && !sent.equals(read(response))) throw invalid();
    }

    private static JSONException invalid() {
        return new JSONException("예약 추가 정보를 확인할 수 없습니다.");
    }
}
