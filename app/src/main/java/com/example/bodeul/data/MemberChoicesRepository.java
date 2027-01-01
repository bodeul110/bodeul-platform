package com.example.bodeul.data;

import com.example.bodeul.domain.model.MemberChoices;

public interface MemberChoicesRepository {
    record Impact(boolean ongoing, boolean incomplete) {}

    void load(String uid, RepositoryCallback<MemberChoices> callback);
    void change(String uid, MemberChoices current, MemberChoices.Field field, RepositoryCallback<MemberChoices> callback);
    void inspect(String uid, RepositoryCallback<Impact> callback);
}
