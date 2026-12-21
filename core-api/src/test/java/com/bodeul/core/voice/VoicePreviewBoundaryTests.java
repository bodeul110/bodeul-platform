package com.bodeul.core.voice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class VoicePreviewBoundaryTests {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(VoiceAnalysisConfiguration.class,
                    VoiceAnalysisWorkerController.class, VoiceReportDraftController.class)
            .withBean(VoiceAnalysisWorkerService.class, () -> mock(VoiceAnalysisWorkerService.class))
            .withBean(VoiceReportDraftService.class, () -> mock(VoiceReportDraftService.class));

    @Test
    void productionAndDefaultPreviewHaveNeitherRoute() {
        for (String profiles : new String[]{"production", "production,preview", "database", "preview"}) {
            runner.withPropertyValues("spring.profiles.active=" + profiles,
                    "bodeul.voice-analysis.enabled=" + !"preview".equals(profiles))
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean(VoiceReportDraftController.class);
                        assertThat(context).doesNotHaveBean(VoiceAnalysisWorkerController.class);
                    });
        }
    }

    @Test
    void optInRequiresDevelopmentProjectWorkerAndDedicatedStorage() {
        var enabled = runner.withPropertyValues("spring.profiles.active=preview",
                "bodeul.voice-analysis.enabled=true",
                "bodeul.voice-analysis.recording-bucket=bodeul-dev-voice-test",
                "bodeul.voice-analysis.worker-key=" + "t".repeat(32));
        enabled.withPropertyValues("FIREBASE_PROJECT_ID=bodeul-prod-110")
                .run(context -> assertThat(context).hasFailed());
        enabled.withPropertyValues("FIREBASE_PROJECT_ID=bodeul-dev").run(context -> {
            assertThat(context).hasSingleBean(VoiceReportDraftController.class);
            assertThat(context).hasSingleBean(VoiceAnalysisWorkerController.class);
        });
    }
}
