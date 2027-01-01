package com.example.bodeul.ui.common;

import android.telephony.PhoneNumberUtils;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.LeadingMarginSpan;
import android.widget.TextView;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.BookingCareDetails;

/** 환자와 담당 매니저에게만 보이는 전달사항의 읽기 형식. */
public final class BookingCareText {
    private BookingCareText() {}

    public static CharSequence questions(TextView target, BookingCareDetails details) {
        if (details.questions().isEmpty()) {
            return target.getContext().getText(R.string.instructions_questions_empty);
        }
        SpannableStringBuilder text = new SpannableStringBuilder();
        int number = 1;
        for (String question : details.questions()) {
            if (text.length() > 0) text.append('\n');
            int start = text.length();
            String prefix = number++ + ". ";
            text.append(prefix).append(question);
            // 긴 질문의 두 번째 줄은 번호가 아닌 본문 시작점에 맞춘다.
            int indent = Math.round(target.getPaint().measureText(prefix));
            text.setSpan(new LeadingMarginSpan.Standard(0, indent), start, text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    public static String emergencyPhone(BookingCareDetails details) {
        String number = details.emergencyPhone();
        String formatted = PhoneNumberUtils.formatNumber(number, "KR");
        return formatted == null ? number : formatted;
    }
}
