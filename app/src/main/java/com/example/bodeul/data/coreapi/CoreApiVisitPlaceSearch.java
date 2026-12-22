package com.example.bodeul.data.coreapi;

import android.content.Context;

import androidx.annotation.Nullable;
import com.example.bodeul.BuildConfig;
import com.example.bodeul.R;
import com.example.bodeul.data.RepositoryCallback;
import com.example.bodeul.data.VisitPlaceSearch;
import com.example.bodeul.data.firebase.FirebaseSupport;
import com.example.bodeul.domain.model.BookingHospitalSelection;
import com.example.bodeul.domain.model.BookingPlace;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public final class CoreApiVisitPlaceSearch implements VisitPlaceSearch {
    private final CoreApiAuthenticatedClient client;
    private final String uid;
    private final String failure;

    @Nullable public static VisitPlaceSearch available(Context context) {
        if (!BuildConfig.DEBUG || !FirebaseSupport.isConfigured(context)
                || !"bodeul-dev".equals(FirebaseApp.getInstance().getOptions().getProjectId())) return null;
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? null : new CoreApiVisitPlaceSearch(context, user.getUid());
    }

    private CoreApiVisitPlaceSearch(Context context, String uid) {
        this.uid = uid;
        client = new CoreApiAuthenticatedClient(context);
        failure = context.getString(R.string.visit_search_failed);
    }

    @Override public void search(BookingHospitalSelection hospital, Kind kind, String query,
            RepositoryCallback<List<BookingPlace>> callback) {
        if (!BookingPlace.hasCenter(hospital) || kind == null
                || (kind == Kind.MEETING && (query == null || query.trim().isEmpty() || query.length() > 100))) {
            callback.onError(failure);
            return;
        }
        client.executeForAccount(uid, (id, check) -> {
            JSONObject request = new JSONObject().put("kind", kind.name())
                    .put("hospitalLatitude", hospital.getHospitalLatitude())
                    .put("hospitalLongitude", hospital.getHospitalLongitude());
            if (kind == Kind.MEETING) request.put("query", query.trim());
            JSONObject result = client.requestJson("POST", "/api/places/visit", request, id, check);
            int radius = result.getInt("radiusMeters");
            JSONArray places = result.getJSONArray("places");
            List<BookingPlace> list = new ArrayList<>();
            for (int i = 0; i < places.length(); i++) {
                JSONObject place = places.getJSONObject(i);
                BookingPlace option = new BookingPlace(hospital, place.getString("name"),
                        place.isNull("address") ? "" : place.getString("address"),
                        place.getDouble("latitude"), place.getDouble("longitude"), radius);
                if ((option.selectable || kind == Kind.MEETING) && option.label().length() <= 300) list.add(option);
            }
            return list;
        }, callback, failure, "예약 장소 검색");
    }
}
