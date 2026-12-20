package com.archvizon.service.interfaces;

import com.archvizon.dto.request.*;

import java.util.Map;

public interface AuthService {

    Map<String, Object> registerFirm(RegisterFirmRequest request);

    Map<String, Object> login(LoginRequest request);

    Map<String, Object> getProfile(String userId);

    Map<String, Object> forgotPassword(String email);

    Map<String, Object> resetPassword(ResetPasswordRequest request);

    Map<String, Object> updateProfile(String userId, UpdateProfileRequest request);

    Map<String, Object> verifyEmail(String token);

    Map<String, Object> resendVerificationEmail(String userId);

    Map<String, Object> acceptClientInvite(AcceptClientInviteRequest request);
}
