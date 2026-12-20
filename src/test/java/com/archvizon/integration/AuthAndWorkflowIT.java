package com.archvizon.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndWorkflowIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private MongoTemplate mongoTemplate;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void cleanBefore() {
        mongoTemplate.getDb().drop();
    }

    @AfterEach
    void cleanAfter() {
        mongoTemplate.getDb().drop();
    }

    @Test
    @DisplayName("Full Spring Security filter chain rejects unauthenticated & query-param tokens and authorizes HttpOnly cookies")
    void testSecurityChainAndCookieAuth() throws Exception {
        mockMvc.perform(get("/api/v1/projects"))
            .andExpect(status().isUnauthorized());

        MvcResult reg = mockMvc.perform(post("/api/v1/auth/register-firm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firmName": "Alpha Studio",
                      "organizationType": "ARCHITECTURAL_FIRM",
                      "name": "Alpha Owner",
                      "email": "alpha@studio.com",
                      "password": "Password123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(cookie().exists("archvizon_token"))
            .andReturn();

        String jwt = objectMapper.readTree(reg.getResponse().getContentAsString())
            .path("data").path("token").asText();
        assertFalse(jwt.isBlank());

        // Query param token must be rejected with 401
        mockMvc.perform(get("/api/v1/auth/me").param("token", jwt))
            .andExpect(status().isUnauthorized());

        // Cookie auth works against real MongoDB
        mockMvc.perform(get("/api/v1/auth/me").cookie(new Cookie("archvizon_token", jwt)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.user.email").value("alpha@studio.com"))
            .andExpect(jsonPath("$.data.user.role").value("FIRM_OWNER"));
    }

    @Test
    @DisplayName("Multi-tenant workspace isolation + project brief + service request + agreement + public review portal + PDF invoice")
    void testEndToEndWorkflowAndTenantIsolation() throws Exception {
        // 1. Register Tenant A
        MvcResult regA = mockMvc.perform(post("/api/v1/auth/register-firm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firmName": "Skyline Viz",
                      "organizationType": "ARCHITECTURAL_FIRM",
                      "name": "Ramesh Sharma",
                      "email": "ramesh@skyline.com",
                      "password": "Password123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        JsonNode aNode = objectMapper.readTree(regA.getResponse().getContentAsString()).path("data");
        String tokenA = aNode.path("token").asText();
        String userAId = aNode.path("user").path("id").asText();

        // RBAC check: FIRM_OWNER cannot access ADMIN-only role mutation
        mockMvc.perform(patch("/api/v1/users/" + userAId + "/role")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"ADMIN\"}"))
            .andExpect(status().isForbidden());

        // 2. Create Project & Service Request under Tenant A
        MvcResult createRes = mockMvc.perform(post("/api/v1/projects")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "name": "Gorakhpur Heights",
                      "propertyType": "RESIDENTIAL",
                      "agreement": {
                        "clientName": "Skyline Dev",
                        "budget": 50000,
                        "currency": "INR",
                        "includedRevisionRounds": 2
                      },
                      "services": [
                        { "serviceType": "CGI_RENDERING" }
                      ]
                    }
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.data.project.status").value("DRAFT"))
            .andReturn();

        String projectId = objectMapper.readTree(createRes.getResponse().getContentAsString())
            .path("data").path("project").path("id").asText();

        // 3. Submit project & lock agreement
        mockMvc.perform(post("/api/v1/projects/" + projectId + "/submit")
                .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        mockMvc.perform(post("/api/v1/projects/" + projectId + "/agreement/lock")
                .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.project.agreement.clientAccepted").value(true));

        // 4. Generate private review token & verify public review portal + PDF invoice
        MvcResult linkRes = mockMvc.perform(post("/api/v1/projects/" + projectId + "/review-link")
                .header("Authorization", "Bearer " + tokenA))
            .andExpect(status().isOk())
            .andReturn();

        String reviewToken = objectMapper.readTree(linkRes.getResponse().getContentAsString())
            .path("data").path("reviewLink").path("reviewToken").asText();

        mockMvc.perform(get("/api/v1/review/" + reviewToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.project.name").value("Gorakhpur Heights"))
            .andExpect(jsonPath("$.data.commercialSummary.originalPrice").value(50000.0));

        mockMvc.perform(get("/api/v1/review/" + reviewToken + "/invoice"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andExpect(content().string(startsWith("%PDF-1.4")));

        // 5. Register Tenant B and verify 403 cross-tenant isolation
        MvcResult regB = mockMvc.perform(post("/api/v1/auth/register-firm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firmName": "Other Studio",
                      "organizationType": "DEVELOPER",
                      "name": "Other User",
                      "email": "other@studio.com",
                      "password": "Password123!"
                    }
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        String tokenB = objectMapper.readTree(regB.getResponse().getContentAsString())
            .path("data").path("token").asText();

        mockMvc.perform(get("/api/v1/projects/" + projectId)
                .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isForbidden());
    }
}
