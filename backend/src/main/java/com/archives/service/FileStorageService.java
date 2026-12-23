package com.archives.service;

import com.archives.common.BizException;
import com.archives.config.ArchiveProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileStorageService {
    public static final Set<String> ALLOWED_EXTS = Set.of("jpg", "jpeg", "png", "webp", "pdf");

    private final ArchiveProperties properties;

    public record StoredFileInfo(String relativePath, String ext, String mimeType, long size, String sha256) {}

    public Path getStorageRoot() {
        return Paths.get(properties.getStorageRoot()).toAbsolutePath().normalize();
    }

    public String extractExt(String filename) {
        if (filename == null) return "";
        int idx = filename.lastIndexOf('.');
        if (idx < 0 || idx == filename.length() - 1) return "";
        return filename.substring(idx + 1).toLowerCase();
    }

    public String detectMimeType(String ext) {
        return switch (ext.toLowerCase()) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "png" -> "image/png";
            case "webp" -> "image/webp";
            case "pdf" -> "application/pdf";
            default -> "application/octet-stream";
        };
    }

    public StoredFileInfo saveBytes(byte[] bytes, String originalName) {
        String ext = extractExt(originalName);
        if (!ALLOWED_EXTS.contains(ext)) {
            throw new BizException("不支持的文件类型: ." + ext + "（仅支持 JPG/JPEG/PNG/WEBP/PDF）");
        }
        if (bytes.length == 0) {
            throw new BizException("文件内容为空: " + originalName);
        }
        if (bytes.length > properties.getMaxSingleFileBytes()) {
            throw new BizException("单文件超过 50MB 限制: " + originalName);
        }

        LocalDate today = LocalDate.now();
        String relPath = String.format("archives/%04d/%02d/%s.%s",
                today.getYear(), today.getMonthValue(), UUID.randomUUID().toString().replace("-", ""), ext);
        Path fullPath = resolveSafe(relPath);
        try {
            Files.createDirectories(fullPath.getParent());
            Files.write(fullPath, bytes);
        } catch (IOException e) {
            throw new BizException(500, "保存文件失败: " + e.getMessage());
        }

        return new StoredFileInfo(relPath, ext, detectMimeType(ext), bytes.length, sha256Hex(bytes));
    }

    public Path resolveSafe(String relativePath) {
        Path root = getStorageRoot();
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new BizException(403, "非法文件路径");
        }
        return resolved;
    }

    public byte[] readBytes(String relativePath) {
        Path full = resolveSafe(relativePath);
        if (!Files.exists(full)) {
            throw new BizException(404, "物理文件不存在");
        }
        try {
            return Files.readAllBytes(full);
        } catch (IOException e) {
            throw new BizException(500, "读取文件失败");
        }
    }

    public void deleteQuietly(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return;
        try {
            Path full = resolveSafe(relativePath);
            Files.deleteIfExists(full);
        } catch (Exception ignored) {
        }
    }

    /** 校验 ZIP 条目名防 Zip-Slip 路径穿越 */
    public static String sanitizeZipEntryName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new BizException("ZIP 内存在空文件名条目");
        }
        String normalized = rawName.replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains(":") || normalized.contains("..")) {
            throw new BizException("检测到不安全的 ZIP 条目路径: " + rawName);
        }
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] readLimited(InputStream is, long maxBytes, String name) throws IOException {
        byte[] buf = is.readNBytes((int) Math.min(maxBytes + 1, Integer.MAX_VALUE));
        if (buf.length > maxBytes) {
            throw new BizException("ZIP 内单文件超过 50MB 限制: " + name);
        }
        return buf;
    }
}
