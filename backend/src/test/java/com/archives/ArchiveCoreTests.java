package com.archives;

import com.archives.common.BizException;
import com.archives.config.ArchiveProperties;
import com.archives.security.AuthUser;
import com.archives.security.JwtUtil;
import com.archives.service.FileStorageService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class ArchiveCoreTests {

    @Test
    void jwtRoundTripShouldPreserveUserAndRole() {
        ArchiveProperties props = new ArchiveProperties();
        props.getJwt().setSecret("TestSecretKeyForArchivesJwtUnitTests2026!!");
        props.getJwt().setExpireHours(2);
        JwtUtil jwtUtil = new JwtUtil(props);

        AuthUser orig = new AuthUser(7L, "20907452", "测试学生", "STUDENT");
        String token = jwtUtil.generateToken(orig);
        AuthUser parsed = jwtUtil.parseToken(token);

        assertEquals(7L, parsed.id());
        assertEquals("20907452", parsed.username());
        assertEquals("STUDENT", parsed.role());
        assertFalse(parsed.isAdmin());
    }

    @Test
    void zipEntrySanitizerShouldBlockTraversal() {
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("../evil.jpg"));
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("/etc/passwd"));
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("C:\\win\\a.jpg"));
        assertEquals("10295461.jpg", FileStorageService.sanitizeZipEntryName("folder/10295461.jpg"));
    }

    @Test
    void sha256ShouldBeStable64HexChars() {
        String h1 = FileStorageService.sha256Hex("hello".getBytes(StandardCharsets.UTF_8));
        String h2 = FileStorageService.sha256Hex("hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(64, h1.length());
        assertEquals(h1, h2);
    }
}
