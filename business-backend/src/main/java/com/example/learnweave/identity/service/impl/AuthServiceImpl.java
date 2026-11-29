package com.example.learnweave.identity.service.impl;

import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.LoginRequest;
import com.example.learnweave.identity.security.SessionManager;
import com.example.learnweave.identity.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {
    private final SessionManager sessionManager;

    @Override
    public IdentityResponse login(LoginRequest body, HttpServletRequest request, HttpServletResponse response){
        return sessionManager.login(body,request,response);
    }

    @Override
    public IdentityResponse me(HttpServletRequest request){
        return sessionManager.current(request);
    }

    @Override
    public void refresh(HttpServletRequest request,HttpServletResponse response){
        sessionManager.refresh(request,response);
    }

    @Override
    public void logout(HttpServletRequest request,HttpServletResponse response){
        sessionManager.logout(request,response);
    }
    @Override
    public String csrf(HttpServletRequest request,HttpServletResponse response){
        return sessionManager.csrf(request,response);
    }

    @Override
    public void clearCookies(HttpServletResponse response) {
        sessionManager.clearCookies(response);
    }
}
