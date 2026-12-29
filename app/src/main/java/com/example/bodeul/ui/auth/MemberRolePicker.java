package com.example.bodeul.ui.auth;

import android.content.Context;

import com.example.bodeul.R;
import com.example.bodeul.domain.model.UserRole;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/** 인증 요청에 필요한 역할만 제시한다. 관리자 진입은 별도의 고정 경로로 한정한다. */
final class MemberRolePicker {
    private MemberRolePicker() {}

    interface Selection {
        void onSelected(UserRole role);
    }

    static void show(Context context, boolean includeManager, Selection selection) {
        UserRole[] roles = includeManager
                ? new UserRole[]{UserRole.PATIENT, UserRole.GUARDIAN, UserRole.MANAGER}
                : new UserRole[]{UserRole.PATIENT, UserRole.GUARDIAN};
        CharSequence[] labels = new CharSequence[roles.length];
        for (int i = 0; i < roles.length; i++) {
            switch (roles[i]) {
                case PATIENT: labels[i] = context.getString(R.string.login_role_patient); break;
                case GUARDIAN: labels[i] = context.getString(R.string.login_role_guardian); break;
                case MANAGER: labels[i] = context.getString(R.string.login_role_manager); break;
                default: throw new IllegalStateException("일반 회원 역할만 선택할 수 있습니다.");
            }
        }
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.final_login_role_title)
                .setItems(labels, (dialog, which) -> selection.onSelected(roles[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
