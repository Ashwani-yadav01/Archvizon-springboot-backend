package com.archvizon.controller;

import com.archvizon.config.AppProperties;
import com.archvizon.dto.request.*;
import com.archvizon.dto.response.ApiResponse;
import com.archvizon.security.JwtAuthenticationFilter;
import com.archvizon.security.UserPrincipal;
import com.archvizon.service.interfaces.AuthService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AppProperties appProperties;

    @PostMapping("/register-firm")
    public ResponseEntity<ApiResponse<Map<String, Object>>> registerFirm(
        @Valid @RequestBody RegisterFirmRequest request,
        HttpServletResponse response
    ) {
        Map<String, Object> result = authService.registerFirm(request);
        setAuthCookie(response, (String) result.get("token"));
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(ApiResponse.success("Firm and administrative owner registered successfully", result));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<Map<String, Object>>> login(
        @Valid @RequestBody LoginRequest request,
        HttpServletResponse response
    ) {
        Map<String, Object> result = authService.login(request);
        setAuthCookie(response, (String) result.get("token"));
        return ResponseEntity.ok(ApiResponse.success("Login successful", result));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Map<String, Object>>> logout(HttpServletResponse response) {
        clearAuthCookie(response);
        return ResponseEntity.ok(ApiResponse.success("Logged out successfully", Map.of()));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCurrentUser(@AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Object> user = authService.getProfile(principal.getId());
        return ResponseEntity.ok(ApiResponse.success("User profile retrieved successfully", Map.of("user", user)));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Map<String, Object>>> forgotPassword(@RequestBody(required = false) Map<String, String> body) {
        String email = body != null ? body.get("email") : "";
        Map<String, Object> result = authService.forgotPassword(email);
        return ResponseEntity.ok(ApiResponse.success((String) result.get("message"), result));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Map<String, Object>>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        Map<String, Object> result = authService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.success((String) result.get("message"), Map.of()));
    }

    @PutMapping("/profile")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateProfile(
        @AuthenticationPrincipal UserPrincipal principal,
        @Valid @RequestBody UpdateProfileRequest request
    ) {
        Map<String, Object> result = authService.updateProfile(principal.getId(), request);
        return ResponseEntity.ok(ApiResponse.success("Profile updated successfully", result));
    }

    @PostMapping("/verify-email")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifyEmail(
        @RequestBody(required = false) Map<String, String> body,
        @RequestParam(required = false) String token
    ) {
        String resolvedToken = body != null && body.get("token") != null ? body.get("token") : token;
        Map<String, Object> result = authService.verifyEmail(resolvedToken);
        return ResponseEntity.ok(ApiResponse.success((String) result.get("message"), Map.of("user", result.get("user"))));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<ApiResponse<Map<String, Object>>> resendVerification(@AuthenticationPrincipal UserPrincipal principal) {
        Map<String, Object> result = authService.resendVerificationEmail(principal.getId());
        return ResponseEntity.ok(ApiResponse.success((String) result.get("message"), result));
    }

    @PostMapping("/accept-client-invite")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acceptClientInvite(
        @RequestBody AcceptClientInviteRequest request,
        HttpServletResponse response
    ) {
        Map<String, Object> result = authService.acceptClientInvite(request);
        setAuthCookie(response, (String) result.get("token"));
        return ResponseEntity.ok(ApiResponse.success("Client invitation accepted successfully", result));
    }

    private void setAuthCookie(HttpServletResponse response, String token) {
        if (token == null || token.isBlank()) return;
        boolean isProd = appProperties != null && appProperties.isProduction();
        ResponseCookie cookie = ResponseCookie.from(JwtAuthenticationFilter.AUTH_COOKIE_NAME, token)
            .httpOnly(true)
            .secure(isProd)
            .sameSite(isProd ? "None" : "Lax")
            .path("/")
            .maxAge(Duration.ofDays(7))
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearAuthCookie(HttpServletResponse response) {
        boolean isProd = appProperties != null && appProperties.isProduction();
        ResponseCookie cookie = ResponseCookie.from(JwtAuthenticationFilter.AUTH_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(isProd)
            .sameSite(isProd ? "None" : "Lax")
            .path("/")
            .maxAge(0)
            .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
