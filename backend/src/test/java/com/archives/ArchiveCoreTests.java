package com.archives;

import com.archives.common.BizException;
import com.archives.config.ArchiveProperties;
import com.archives.dto.ArchiveDtos.StudentRecordItem;
import com.archives.security.AuthUser;
import com.archives.security.JwtUtil;
import com.archives.security.LoginAttemptService;
import com.archives.service.ArchiveService;
import com.archives.service.ExcelExportService;
import com.archives.service.FileStorageService;
import com.archives.service.IpRegionService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ArchiveCoreTests {

    @Test
    void jwtRoundTripShouldPreserveUserAndRole() {
        ArchiveProperties props = new ArchiveProperties();
        props.getJwt().setSecret("TestSecretKeyForArchivesJwtUnitTests2026!!");
        props.getJwt().setExpireHours(2);
        JwtUtil jwtUtil = new JwtUtil(props);

        AuthUser orig = new AuthUser(7L, "20907452", "测试学生", "STUDENT", 1);
        String token = jwtUtil.generateToken(orig);
        AuthUser parsed = jwtUtil.parseToken(token);

        assertEquals(7L, parsed.id());
        assertEquals("20907452", parsed.username());
        assertEquals("STUDENT", parsed.role());
        assertEquals(1, parsed.tokenVersion());
        assertFalse(parsed.isAdmin());
    }

    @Test
    void loginAttemptServiceShouldLockAfterFiveFailuresAndIsolateKeys() {
        LoginAttemptService svc = new LoginAttemptService();
        String u = "test_user_99";
        String ip = "203.0.113.10";
        assertEquals(0, svc.remainingLockSeconds(u, ip));
        for (int i = 1; i < LoginAttemptService.MAX_FAILURES; i++) {
            assertEquals(0, svc.recordFailure(u, ip));
        }
        assertEquals(1, svc.getRemainingAttempts(u, ip));
        long lockSec = svc.recordFailure(u, ip);
        assertTrue(lockSec > 0 && lockSec <= LoginAttemptService.LOCK_SECONDS);
        assertTrue(svc.remainingLockSeconds(u, ip) > 0);
        // 不同 IP 不受影响
        assertEquals(0, svc.remainingLockSeconds(u, "203.0.113.11"));
        // 登录成功后清零
        svc.recordSuccess(u, ip);
        assertEquals(0, svc.remainingLockSeconds(u, ip));
        assertEquals(LoginAttemptService.MAX_FAILURES, svc.getRemainingAttempts(u, ip));
    }

    @Test
    void zipEntrySanitizerShouldBlockTraversal() {
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("../evil.jpg"));
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("/etc/passwd"));
        assertThrows(BizException.class, () -> FileStorageService.sanitizeZipEntryName("C:\\win\\a.jpg"));
        assertEquals("10295461.jpg", FileStorageService.sanitizeZipEntryName("folder/10295461.jpg"));
    }

    @Test
    void zipExtractShouldSupportGbkAndUtf8ChineseNames() throws Exception {
        for (Charset cs : List.of(Charset.forName("GBK"), StandardCharsets.UTF_8)) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(baos, cs)) {
                zos.putNextEntry(new ZipEntry("yu/"));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("yu/学生成绩单.pdf"));
                zos.write("%PDF-1.4-a".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                zos.putNextEntry(new ZipEntry("yu/学生成绩单1.pdf"));
                zos.write("%PDF-1.4-b".getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
            var entries = ArchiveService.extractZipEntries(baos.toByteArray(), 10, 1024 * 1024, 5 * 1024 * 1024);
            assertEquals(2, entries.size(), "charset=" + cs.name());
            assertEquals("学生成绩单.pdf", entries.get(0).name());
            assertEquals("学生成绩单1.pdf", entries.get(1).name());
        }
    }

    @Test
    void sha256ShouldBeStable64HexChars() {
        String h1 = FileStorageService.sha256Hex("hello".getBytes(StandardCharsets.UTF_8));
        String h2 = FileStorageService.sha256Hex("hello".getBytes(StandardCharsets.UTF_8));
        assertEquals(64, h1.length());
        assertEquals(h1, h2);
    }

    @Test
    void excelExportShouldProduceReadableXlsx() throws Exception {
        StudentRecordItem item = new StudentRecordItem();
        item.setArchiveCode("ARC-10000001");
        item.setStudentNo("10000001");
        item.setName("测试同学");
        item.setCollege("计算机科学与技术学院");
        item.setMajor("软件工程");
        item.setGpa(new BigDecimal("3.80"));
        item.setCet4Score(560);
        item.setArchiveComplete(true);
        item.setFileCount(1);

        ExcelExportService svc = new ExcelExportService();
        byte[] bytes = svc.exportStudentSummary(List.of(item));
        assertTrue(bytes.length > 1000);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertEquals("学生档案汇总", wb.getSheetName(0));
            assertEquals("10000001", wb.getSheetAt(0).getRow(1).getCell(1).getStringCellValue());
            assertEquals("完整", wb.getSheetAt(0).getRow(1).getCell(16).getStringCellValue());
        }
    }

    @Test
    void ipRegionFormatterShouldProduceCleanLabels() {
        assertEquals("安徽 · 合肥 · 移动", IpRegionService.formatRegion("中国|0|安徽省|合肥市|移动"));
        assertEquals("上海 · 电信", IpRegionService.formatRegion("中国|0|上海市|上海市|电信"));
        assertEquals("新加坡", IpRegionService.formatRegion("新加坡|0|0|0|0"));
        IpRegionService svc = new IpRegionService();
        svc.init();
        String r = svc.resolve("223.241.138.82");
        assertNotNull(r);
        assertFalse(r.isBlank(), "223.241.138.82 should resolve from bundled ip2region.xdb");
        svc.destroy();
    }
}
