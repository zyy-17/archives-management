package com.archives.service;

import com.archives.entity.AuditLog;
import com.archives.mapper.AuditLogMapper;
import com.archives.security.AuthUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDate;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService {
    private final AuditLogMapper auditLogMapper;
    private final IpRegionService ipRegionService;

    public void record(AuthUser user, String action, String targetType, String targetId, String detail, String result) {
        recordRaw(
                user == null ? null : user.id(),
                user == null ? "" : user.username(),
                user == null ? "" : user.realName(),
                user == null ? "ANONYMOUS" : user.role(),
                action, targetType, targetId, detail, result
        );
    }

    public void recordRaw(Long userId,
                          String username,
                          String realName,
                          String role,
                          String action,
                          String targetType,
                          String targetId,
                          String detail,
                          String result) {
        try {
            AuditLog row = new AuditLog();
            row.setUserId(userId);
            row.setUsername(truncate(username == null ? "" : username, 64));
            row.setRealName(truncate(realName == null ? "" : realName, 64));
            row.setRole(truncate(role == null ? "" : role, 20));
            row.setAction(truncate(action, 40));
            row.setTargetType(truncate(targetType, 40));
            row.setTargetId(truncate(targetId, 64));
            row.setDetail(truncate(detail, 500));
            row.setIpAddr(truncate(resolveClientIp(), 64));
            row.setResult(truncate(result == null ? "SUCCESS" : result, 16));
            auditLogMapper.insert(row);
        } catch (Exception e) {
            // 审计写入失败不影响主流程，仅记录告警
            log.warn("Failed to write audit log {}: {}", action, e.getMessage());
        }
    }

    public Map<String, Object> pageLogs(int pageNum,
                                        int pageSize,
                                        String action,
                                        String role,
                                        String result,
                                        String keyword,
                                        LocalDate startDate,
                                        LocalDate endDate) {
        LambdaQueryWrapper<AuditLog> qw = new LambdaQueryWrapper<AuditLog>()
                .orderByDesc(AuditLog::getCreatedAt, AuditLog::getId);
        if (!isBlank(action)) qw.eq(AuditLog::getAction, action.trim());
        if (!isBlank(role)) qw.eq(AuditLog::getRole, role.trim());
        if (!isBlank(result)) qw.eq(AuditLog::getResult, result.trim());
        if (startDate != null) qw.ge(AuditLog::getCreatedAt, startDate.atStartOfDay());
        if (endDate != null) qw.le(AuditLog::getCreatedAt, endDate.atTime(23, 59, 59));
        if (!isBlank(keyword)) {
            String kw = keyword.trim();
            qw.and(w -> w.like(AuditLog::getUsername, kw)
                    .or().like(AuditLog::getRealName, kw)
                    .or().like(AuditLog::getTargetId, kw)
                    .or().like(AuditLog::getDetail, kw)
                    .or().like(AuditLog::getIpAddr, kw));
        }

        Page<AuditLog> page = auditLogMapper.selectPage(
                new Page<>(Math.max(1, pageNum), Math.min(200, Math.max(1, pageSize))), qw);
        page.getRecords().forEach(row -> row.setIpRegion(ipRegionService.resolve(row.getIpAddr())));
        return Map.of(
                "records", page.getRecords(),
                "total", page.getTotal(),
                "pageNum", page.getCurrent(),
                "pageSize", page.getSize()
        );
    }

    public String getClientIp() {
        return resolveClientIp();
    }

    private String resolveClientIp() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (!(attrs instanceof ServletRequestAttributes sra)) return null;
        HttpServletRequest req = sra.getRequest();
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        String realIp = req.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }
        return req.getRemoteAddr();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
