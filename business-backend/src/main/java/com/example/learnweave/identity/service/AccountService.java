package com.example.learnweave.identity.service;

import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.AdminUserPage;
import com.example.learnweave.identity.dto.AdminUserSummary;
import com.example.learnweave.identity.dto.RegisterRequest;

public interface AccountService {
    IdentityResponse register(RegisterRequest request);

    AdminUserPage listUsers(String actorId, String status, String after, int limit);

    void changePassword(String userId, String currentPassword, String newPassword, String requestId);

    AdminUserSummary changeStatus(String actorId, String targetId, String status,
                                  long expectedVersion, String adminPassword, String requestId);

    AdminUserSummary changeRole(String actorId, String targetId, String role,
                                long expectedVersion, String adminPassword, String requestId);

    void resetPassword(String actorId, String targetId, String password,
                       String adminPassword, String requestId);

    void revokeSessions(String actorId, String targetId, String adminPassword, String requestId);
}
