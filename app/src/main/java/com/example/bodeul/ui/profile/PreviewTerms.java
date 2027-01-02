package com.example.bodeul.ui.profile;

import androidx.annotation.StringRes;
import com.example.bodeul.R;
import com.example.bodeul.domain.model.SignupTerm;

/** 가입과 설정에서 같은 검수 안내를 사용한다. */
public final class PreviewTerms {
    private PreviewTerms() {}

    @StringRes
    public static int detail(SignupTerm term) {
        return switch (term) {
            case PRIVACY -> R.string.preview_privacy_body;
            case SERVICE -> R.string.preview_service_body;
            case SENSITIVE -> R.string.preview_sensitive_body;
            case LOCATION -> R.string.preview_location_body;
            case COLLECTION -> R.string.preview_collection_body;
            case PROMOTIONS -> R.string.preview_promotions_body;
        };
    }
}
