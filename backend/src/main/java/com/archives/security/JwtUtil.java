package com.archives.security;

import com.archives.config.ArchiveProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

@Component
public class JwtUtil {
    private final SecretKey secretKey;
    private final long expireHours;

    public JwtUtil(ArchiveProperties properties) {
        String raw = properties.getJwt().getSecret();
        if (raw == null || raw.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("archive.jwt.secret 长度必须至少为 32 字节");
        }
        this.secretKey = Keys.hmacShaKeyFor(raw.getBytes(StandardCharsets.UTF_8));
        this.expireHours = properties.getJwt().getExpireHours();
    }

    public String generateToken(AuthUser user) {
        Instant now = Instant.now();
        Instant exp = now.plus(expireHours, ChronoUnit.HOURS);
        return Jwts.builder()
                .subject(String.valueOf(user.id()))
                .claim("username", user.username())
                .claim("realName", user.realName() == null ? "" : user.realName())
                .claim("role", user.role())
                .claim("tv", user.tokenVersion())
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(secretKey)
                .compact();
    }

    public AuthUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        Long id = Long.parseLong(claims.getSubject());
        String username = claims.get("username", String.class);
        String realName = claims.get("realName", String.class);
        String role = claims.get("role", String.class);
        Integer tv = claims.get("tv", Integer.class);
        return new AuthUser(id, username, realName, role, tv == null ? 1 : tv);
    }
}
