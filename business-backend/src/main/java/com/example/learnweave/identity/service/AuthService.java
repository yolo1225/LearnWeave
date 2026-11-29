package com.example.learnweave.identity.service;

import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.LoginRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public interface AuthService {
    IdentityResponse login(LoginRequest body, HttpServletRequest request, HttpServletResponse response);
    IdentityResponse me(HttpServletRequest request);
    void refresh(HttpServletRequest request, HttpServletResponse response);
    void logout(HttpServletRequest request,HttpServletResponse response);
    String csrf(HttpServletRequest request,HttpServletResponse response);
    void clearCookies(HttpServletResponse response);
}
