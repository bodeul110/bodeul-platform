package com.bodeul.core.voice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 열쇠가 없거나 짧으면 창구를 닫아 둔다. 빈 열쇠나 추측하기 쉬운 열쇠로 열리면 안 된다. */
@SpringBootTest(properties = "bodeul.voice-analysis.worker-key=short-key")
@AutoConfigureMockMvc
@ActiveProfiles({"local", "voice-analysis-test"})
@Import(VoiceAnalysisWorkerApiIntegrationTests.ApiTestConfiguration.class)
class VoiceWorkerKeyNotConfiguredTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void windowStaysClosedEvenForTheConfiguredShortKey() throws Exception {
        mockMvc.perform(post("/api/internal/voice-analysis/jobs/claim")
                        .header("Authorization", "Bearer short-key"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("voice_analysis_not_configured"));

        mockMvc.perform(post("/api/internal/voice-analysis/jobs/claim"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("voice_analysis_not_configured"));
    }
}
