package com.archives.controller;

import com.archives.common.Result;
import com.archives.dto.AuthDtos;
import com.archives.security.AuthUser;
import com.archives.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    @GetMapping("/health")
    public Result<String> health() {
        return Result.ok("ok");
    }

    @PostMapping("/auth/login")
    public Result<AuthDtos.LoginResponse> login(@Valid @RequestBody AuthDtos.LoginRequest req) {
        return Result.ok(authService.login(req));
    }

    @GetMapping("/auth/me")
    public Result<AuthDtos.UserInfo> me(@AuthenticationPrincipal AuthUser user) {
        return Result.ok(authService.getCurrentUserInfo(user));
    }

    @PostMapping("/auth/change-password")
    public Result<AuthDtos.LoginResponse> changePassword(@AuthenticationPrincipal AuthUser user,
                                                         @Valid @RequestBody AuthDtos.ChangePasswordRequest req) {
        return Result.ok(authService.changePassword(user, req));
    }
}
