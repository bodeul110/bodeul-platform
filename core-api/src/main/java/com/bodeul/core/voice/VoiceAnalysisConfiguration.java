package com.bodeul.core.voice;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(VoiceAnalysisProperties.class)
class VoiceAnalysisConfiguration {
    @Bean
    @Profile("preview & !production")
    @ConditionalOnProperty(name = "bodeul.voice-analysis.enabled", havingValue = "true")
    InitializingBean validateVoicePreview(@Value("${FIREBASE_PROJECT_ID:}") String project,
                                          VoiceAnalysisProperties properties) {
        return () -> {
            if (!"bodeul-dev".equals(project)
                    || !properties.getRecordingBucket().matches("bodeul-dev-voice-[a-z0-9-]+")
                    || properties.getWorkerKey().trim().length() < 32) {
                throw new IllegalStateException("개발용 음성 분석 프로젝트·전용 버킷·작업기 인증 설정이 필요합니다.");
            }
        };
    }
}
