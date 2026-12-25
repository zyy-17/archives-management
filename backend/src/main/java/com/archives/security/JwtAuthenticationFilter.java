package com.archives.security;

import com.archives.entity.SysUser;
import com.archives.mapper.SysUserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtUtil jwtUtil;
    private final SysUserMapper userMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            if (!token.isEmpty()) {
                try {
                    AuthUser parsed = jwtUtil.parseToken(token);
                    SysUser dbUser = userMapper.selectById(parsed.id());
                    int dbTv = (dbUser == null || dbUser.getTokenVersion() == null) ? -1 : dbUser.getTokenVersion();
                    boolean active = dbUser != null && Integer.valueOf(1).equals(dbUser.getStatus());
                    // 校验用户启用状态与 tokenVersion，确保改密/重置密码后旧设备立刻失效
                    if (active && dbTv == parsed.tokenVersion()) {
                        AuthUser liveUser = new AuthUser(dbUser.getId(), dbUser.getUsername(), dbUser.getRealName(), dbUser.getRole(), dbTv);
                        var auth = new UsernamePasswordAuthenticationToken(
                                liveUser,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + dbUser.getRole()))
                        );
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    } else {
                        SecurityContextHolder.clearContext();
                    }
                } catch (Exception e) {
                    log.debug("Invalid JWT token: {}", e.getMessage());
                    SecurityContextHolder.clearContext();
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
