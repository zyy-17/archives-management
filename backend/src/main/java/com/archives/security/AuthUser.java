package com.archives.security;

public record AuthUser(Long id, String username, String realName, String role) {
    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }
}
