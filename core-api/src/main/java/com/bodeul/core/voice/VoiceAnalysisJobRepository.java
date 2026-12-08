package com.bodeul.core.voice;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

interface VoiceAnalysisJobRepository {

    /**
     * 기다리는 일감 하나를 처리 중으로 바꿔 내준다. 같은 일감을 두 작업기에 내주지 않는다.
     * 그 전에 기한이 지난 일감을 되돌리고, 보관 기간이 지난 결과 원문을 파기한다.
     */
    Optional<ClaimedJob> claim(String workerId, Duration lease, int maxAttempts);

    /** 결과를 받아 초안을 준비 상태로 바꾼다. 지금 내준 번호가 아니면 받지 않는다. */
    Settlement complete(UUID jobId, int attempt, String resultJson);

    /** 실패를 받는다. 다시 해 볼 만하고 횟수가 남았으면 대기로, 아니면 실패로 끝낸다. */
    Settlement fail(UUID jobId, int attempt, String errorCode, boolean retryable, int maxAttempts);

    record ClaimedJob(
            UUID id,
            int attempt,
            String audioStoragePath,
            String department,
            Integer speakers,
            LocalDate consultDate) {
    }

    /**
     * @param outcome 받아들였는지, 일감이 없는지, 더 이상 이 작업기의 것이 아닌지
     * @param finished 일감이 끝났는지(완료 또는 실패). 다시 대기로 갔으면 false
     * @param audioStoragePath 끝난 일감의 녹음 위치. 지울 때 쓴다
     */
    record Settlement(Outcome outcome, boolean finished, String audioStoragePath) {

        static Settlement notFound() {
            return new Settlement(Outcome.NOT_FOUND, false, null);
        }

        static Settlement notOwned() {
            return new Settlement(Outcome.NOT_OWNED, false, null);
        }
    }

    enum Outcome {
        ACCEPTED,
        NOT_FOUND,
        NOT_OWNED
    }
}
