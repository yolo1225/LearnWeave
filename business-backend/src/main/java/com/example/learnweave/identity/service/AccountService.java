package com.example.learnweave.identity.service;

import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.RegisterRequest;

public interface AccountService {
    IdentityResponse register(RegisterRequest request);
}
