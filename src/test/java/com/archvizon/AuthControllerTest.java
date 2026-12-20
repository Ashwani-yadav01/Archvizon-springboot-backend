package com.archvizon;

import com.archvizon.config.AppProperties;
import com.archvizon.controller.AuthController;
import com.archvizon.dto.request.LoginRequest;
import com.archvizon.dto.request.RegisterFirmRequest;
import com.archvizon.exception.GlobalExceptionHandler;
import com.archvizon.service.interfaces.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    private AppProperties appProperties;
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        appProperties = new AppProperties();
        AuthController authController = new AuthController(authService, appProperties);
        mockMvc = MockMvcBuilders.standaloneSetup(authController)
            .setControllerAdvice(new GlobalExceptionHandler(appProperties))
            .build();
    }

    @Test
    @DisplayName("POST /api/v1/auth/register-firm should register firm owner and set HttpOnly cookie")
    void testRegisterFirmSuccess() throws Exception {
        RegisterFirmRequest request = RegisterFirmRequest.builder()
            .firmName("Studio Skyline")
            .organizationType("ARCHITECTURAL_FIRM")
            .name("John Doe")
            .email("john@example.com")
            .password("Password123!")
            .build();

        Map<String, Object> serviceResult = Map.of(
            "token", "mock-jwt-token",
            "user", Map.of("id", "user-123", "name", "John Doe", "email", "john@example.com", "role", "FIRM_OWNER")
        );

        when(authService.registerFirm(any(RegisterFirmRequest.class))).thenReturn(serviceResult);

        mockMvc.perform(post("/api/v1/auth/register-firm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("archvizon_token=mock-jwt-token")))
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Firm and administrative owner registered successfully"))
            .andExpect(jsonPath("$.data.token").value("mock-jwt-token"))
            .andExpect(jsonPath("$.data.user.name").value("John Doe"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/login should authenticate user and set auth cookie")
    void testLoginSuccess() throws Exception {
        LoginRequest request = LoginRequest.builder()
            .email("john@example.com")
            .password("Password123!")
            .build();

        Map<String, Object> serviceResult = Map.of(
            "token", "mock-jwt-token",
            "user", Map.of("id", "user-123", "name", "John Doe", "email", "john@example.com")
        );

        when(authService.login(any(LoginRequest.class))).thenReturn(serviceResult);

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("archvizon_token=mock-jwt-token")))
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Login successful"))
            .andExpect(jsonPath("$.data.token").value("mock-jwt-token"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/logout clears archvizon_token cookie")
    void testLogoutClearsCookie() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("archvizon_token=")))
            .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")))
            .andExpect(jsonPath("$.success").value(true))
            .andExpect(jsonPath("$.message").value("Logged out successfully"));
    }

    @Test
    @DisplayName("POST /api/v1/auth/login with invalid email returns 400 validation error")
    void testLoginInvalidEmail() throws Exception {
        LoginRequest request = LoginRequest.builder()
            .email("not-an-email")
            .password("short")
            .build();

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.success").value(false));
    }
}
