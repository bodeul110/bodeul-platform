package com.example.bodeul.data;

/** 이메일 링크와 로컬 코드 검증 결과를 분리한다. 재설정 링크나 키는 화면에 전달하지 않는다. */
public interface PasswordRecovery {
    enum Result { LINK, SENT, VERIFIED, CHANGED, INVALID, EXPIRED, LIMITED, FAILED, UNAVAILABLE }
    interface Callback { void accept(Result result); }

    void request(String email, Callback callback);

    interface ByCode extends PasswordRecovery {
        void verify(String digits, Callback callback);
        void change(String password, Callback callback);
        void clear();
    }

    static PasswordRecovery byLink(AuthRepository repository) {
        return (email, callback) -> {
            if (!repository.isFirebaseBacked()) {
                callback.accept(Result.UNAVAILABLE);
                return;
            }
            repository.resetPassword(email, new RepositoryCallback<Void>() {
                @Override public void onSuccess(Void unused) { callback.accept(Result.LINK); }
                @Override public void onError(String ignored) { callback.accept(Result.FAILED); }
            });
        };
    }
}
