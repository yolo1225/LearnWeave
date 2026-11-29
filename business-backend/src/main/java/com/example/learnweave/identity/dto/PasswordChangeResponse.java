package com.example.learnweave.identity.dto;

public record PasswordChangeResponse(boolean changed, boolean reloginRequired) {
}
