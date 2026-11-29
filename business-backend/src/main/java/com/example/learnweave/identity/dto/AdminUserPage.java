package com.example.learnweave.identity.dto;

import java.util.List;

public record AdminUserPage(List<AdminUserSummary> items, String nextCursor) {
}
