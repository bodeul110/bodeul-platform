package com.bodeul.core.voice;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(VoiceAnalysisProperties.class)
class VoiceAnalysisConfiguration {
}
