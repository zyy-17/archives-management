package com.archives.service;

import com.archives.common.BizException;
import com.archives.dto.AuthDtos;
import com.archives.entity.StudentProfile;
import com.archives.entity.SysUser;
import com.archives.mapper.StudentProfileMapper;
import com.archives.mapper.SysUserMapper;
import com.archives.security.AuthUser;
import com.archives.security.JwtUtil;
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

    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest req) {
        String username = req.getUsername().trim();
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, username));
        if (user == null || !passwordEncoder.matches(req.getPassword(), user.getPasswordHash())) {
            auditLogService.recordRaw(null, username, "", "ANONYMOUS", "LOGIN", "USER", username, "登录失败：用户名或密码错误", "FAIL");
            throw new BizException(401, "用户名或密码错误");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            auditLogService.recordRaw(user.getId(), user.getUsername(), user.getRealName(), user.getRole(), "LOGIN", "USER", user.getUsername(), "登录失败：账号已被禁用", "BLOCKED");
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }

        AuthUser principal = new AuthUser(user.getId(), user.getUsername(), user.getRealName(), user.getRole());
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

    public void changePassword(AuthUser authUser, AuthDtos.ChangePasswordRequest req) {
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
        user.setPasswordHash(passwordEncoder.encode(req.getNewPassword()));
        user.setMustChangePwd(0);
        userMapper.updateById(user);
        auditLogService.record(authUser, "CHANGE_PWD", "USER", authUser.username(), "修改登录密码成功", "SUCCESS");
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
