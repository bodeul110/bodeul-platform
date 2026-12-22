package com.example.bodeul.data;

/** 화면 조회와 별도로 현재 로그인한 환자가 리포트 소유자인지 확인한다. */
public interface ReportExportAccess {
    boolean isCurrent(String uid);

    /** 로그아웃·계정 변경 시 공유를 회수한다. 반환값은 감시를 해제할 때 호출한다. */
    Runnable watchAccount(String uid, Runnable onChange);

    void verifyPatient(String uid, String patientId, RepositoryCallback<Boolean> callback);
}
