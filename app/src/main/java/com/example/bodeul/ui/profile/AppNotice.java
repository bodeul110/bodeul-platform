package com.example.bodeul.ui.profile;

import androidx.annotation.StringRes;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.example.bodeul.ui.home.ClientHomeNotice;
import com.example.bodeul.ui.home.ClientHomeNoticeProvider;

import java.util.ArrayList;
import java.util.List;

/** 앱에 포함된 변경 안내다. 날짜는 개발 브랜치 반영 시각(KST)이며, 상시 안내에는 날짜를 붙이지 않는다. */
record AppNotice(@StringRes int category, @StringRes int title, @StringRes int body, String date) {
    static List<AppNotice> forRole(UserRole role) {
        List<AppNotice> notices = new ArrayList<>();
        if (role == UserRole.PATIENT) {
            notices.add(new AppNotice(R.string.batch_notice, R.string.notice_cancel_title,
                    R.string.notice_cancel_body, "26.12.22 23:54"));
        }
        notices.add(new AppNotice(R.string.batch_update, R.string.notice_chat_title,
                R.string.notice_chat_body, "26.12.22 23:36"));
        if (role == UserRole.PATIENT) {
            notices.add(new AppNotice(R.string.batch_update, R.string.notice_instruction_title,
                    R.string.notice_instruction_body, "26.12.22 23:08"));
        } else if (role == UserRole.MANAGER) {
            notices.add(new AppNotice(R.string.batch_notice, R.string.notice_schedule_title,
                    R.string.notice_schedule_body, "26.12.22 21:20"));
        } else if (role == UserRole.GUARDIAN) {
            notices.add(new AppNotice(R.string.batch_notice, R.string.notice_sharing_title,
                    R.string.notice_sharing_body, "26.12.22 21:00"));
        }
        for (ClientHomeNotice article : new ClientHomeNoticeProvider().createNotices(role)) {
            notices.add(new AppNotice(R.string.batch_other, article.getTitleResId(), article.getBodyResId(), ""));
        }
        return notices;
    }
}
