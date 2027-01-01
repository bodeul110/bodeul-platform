package com.bodeul.core.session;

import com.bodeul.core.auth.AppUserRepository.AppUser;
import java.util.Map;
import java.util.UUID;

/** 채팅 접근이 확인된 활성 예약과 담당자만 전달받는 개발용 프로필 조회 경계. */
public interface ChatPortraits {
    Map<UUID, byte[]> allowedPortraits(AppUser actor, Map<UUID, UUID> assignments);
}
