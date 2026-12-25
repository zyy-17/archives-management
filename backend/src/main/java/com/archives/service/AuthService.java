package com.archives.service;

import com.archives.common.BizException;
import com.archives.dto.AuthDtos;
import com.archives.entity.StudentProfile;
import com.archives.entity.SysUser;
import com.archives.mapper.StudentProfileMapper;
import com.archives.mapper.SysUserMapper;
import com.archives.security.AuthUser;
import com.archives.security.JwtUtil;
import com.archives.security.LoginAttemptService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final SysUserMapper userMapper;
    private final StudentProfileMapper studentMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final AuditLogService auditLogService;
    private final LoginAttemptService loginAttemptService;

    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest req) {
        String username = req.getUsername().trim();
        String clientIp = auditLogService.getClientIp();

        long lockedSec = loginAttemptService.remainingLockSeconds(username, clientIp);
        if (lockedSec > 0) {
            long mins = Math.max(1, (lockedSec + 59) / 60);
            auditLogService.recordRaw(null, username, "", "ANONYMOUS", "LOGIN_LOCKED", "USER", username,
                    "登录被锁定拦截（剩余约 " + mins + " 分钟）", "BLOCKED");
            throw new BizException(429, "密码连续错误次数过多，请 " + mins + " 分钟后再试");
        }

        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            long lockNow = loginAttemptService.recordFailure(username, clientIp);
            if (lockNow > 0) {
                long mins = Math.max(1, (lockNow + 59) / 60);
                auditLogService.recordRaw(null, username, "", "ANONYMOUS", "LOGIN_LOCKED", "USER", username,
                        "连续失败 " + LoginAttemptService.MAX_FAILURES + " 次，已触发锁定 " + mins + " 分钟", "BLOCKED");
                throw new BizException(429, "密码连续错误 " + LoginAttemptService.MAX_FAILURES + " 次，账号已暂时锁定 " + mins + " 分钟");
            }
            int left = loginAttemptService.getRemainingAttempts(username, clientIp);
            auditLogService.recordRaw(null, username, "", "ANONYMOUS", "LOGIN", "USER", username,
                    "登录失败：用户名或密码错误（剩余 " + left + " 次）", "FAIL");
            throw new BizException(401, "用户名或密码错误（还可尝试 " + left + " 次）");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            auditLogService.recordRaw(user.getId(), user.getUsername(), user.getRealName(), user.getRole(),
                    "LOGIN", "USER", user.getUsername(), "登录失败：账号已被禁用", "BLOCKED");
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }

        loginAttemptService.recordSuccess(username, clientIp);
        int tv = user.getTokenVersion() == null ? 1 : user.getTokenVersion();
        AuthUser principal = new AuthUser(user.getId(), user.getUsername(), user.getRealName(), user.getRole(), tv);
        auditLogService.record(principal, "LOGIN", "USER", user.getUsername(), "登录成功", "SUCCESS");
        AuthDtos.LoginResponse resp = new AuthDtos.LoginResponse();
        resp.setToken(jwtUtil.generateToken(principal));
        resp.setUser(buildUserInfo(user));
        return resp;
    }

    public AuthDtos.UserInfo getCurrentUserInfo(AuthUser authUser) {
        SysUser user = userMapper.selectById(authUser.id());
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        return buildUserInfo(user);
    }

    public AuthDtos.LoginResponse changePassword(AuthUser authUser, AuthDtos.ChangePasswordRequest req) {
        SysUser user = userMapper.selectById(authUser.id());
        if (user == null) {
            throw new BizException(401, "用户不存在");
        }
        if (!passwordEncoder.matches(req.getOldPassword(), user.getPasswordHash())) {
            throw new BizException("原密码不正确");
        }
        if (req.getOldPassword().equals(req.getNewPassword())) {
            throw new BizException("新密码不能与原密码相同");
        }
        int nextTv = (user.getTokenVersion() == null ? 1 : user.getTokenVersion()) + 1;
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        user.setMustChangePwd(0);
        user.setTokenVersion(nextTv);
        userMapper.updateById(user);
        auditLogService.record(authUser, "CHANGE_PWD", "USER", authUser.username(),
                "修改登录密码成功（已踢出旧设备登录态）", "SUCCESS");

        // 为当前会话签发新 tokenVersion 令牌，避免修改者本人被踢下线
        AuthUser refreshed = new AuthUser(user.getId(), user.getUsername(), user.getRealName(), user.getRole(), nextTv);
        AuthDtos.LoginResponse resp = new AuthDtos.LoginResponse();
        resp.setToken(jwtUtil.generateToken(refreshed));
        resp.setUser(buildUserInfo(user));
        return resp;
    }

    private AuthDtos.UserInfo buildUserInfo(SysUser user) {
        AuthDtos.UserInfo info = new AuthDtos.UserInfo();
        info.setId(user.getId());
        info.setUsername(user.getUsername());
        info.setRealName(user.getRealName());
        info.setRole(user.getRole());
        info.setMustChangePwd(user.getMustChangePwd() != null && user.getMustChangePwd() == 1);
        if ("STUDENT".equals(user.getRole())) {
            StudentProfile profile = studentMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                    .eq(StudentProfile::getUserId, user.getId()));
            if (profile != null) {
                info.setStudentNo(profile.getStudentNo());
                info.setArchiveCode(profile.getArchiveCode());
            }
        }
        return info;
    }
}
