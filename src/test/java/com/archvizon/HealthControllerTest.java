package com.archvizon;

import com.archvizon.controller.HealthController;
import com.archvizon.service.interfaces.EmailService;
import com.archvizon.service.interfaces.StorageService;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class HealthControllerTest {

    @Mock
    private MongoTemplate mongoTemplate;

    @Mock
    private StorageService storageService;

    @Mock
    private EmailService emailService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        HealthController controller = new HealthController(mongoTemplate, storageService, emailService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(storageService.getStorageInfo()).thenReturn(Map.of("provider", "local"));
        when(emailService.isConfigured()).thenReturn(false);
    }

    @Test
    @DisplayName("GET /api/v1/health returns 200 and healthy status when database is connected")
    void testHealthEndpointHealthy() throws Exception {
        when(mongoTemplate.executeCommand(any(Document.class))).thenReturn(new Document("ok", 1.0));

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Archvizon API is operational"))
            .andExpect(jsonPath("$.data.status").value("healthy"))
            .andExpect(jsonPath("$.data.database").value("connected"))
            .andExpect(jsonPath("$.data.storageProvider").value("local"))
            .andExpect(jsonPath("$.data.emailConfigured").value(false))
            .andExpect(jsonPath("$.data.timestamp").exists());
    }

    @Test
    @DisplayName("GET /api/v1/health returns 503 when database is disconnected")
    void testHealthEndpointDegraded() throws Exception {
        when(mongoTemplate.executeCommand(any(Document.class))).thenThrow(new RuntimeException("Connection refused"));

        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.success").value(false))
            .andExpect(jsonPath("$.data.status").value("unhealthy"))
            .andExpect(jsonPath("$.data.database").value("disconnected"));
    }
}
