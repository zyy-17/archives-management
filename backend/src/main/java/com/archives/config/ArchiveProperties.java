package com.archives.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Data
@Component
@ConfigurationProperties(prefix = "archive")
public class ArchiveProperties {
    private String storageRoot = "D:/develop/java/archives-management/storage";
    private String ocrServiceUrl = "http://127.0.0.1:8009";
    private int ocrTimeoutSeconds = 60;
    private long maxSingleFileBytes = 52428800L;
    private int maxZipEntries = 150;
    private long maxZipTotalBytes = 524288000L;
    private Watermark watermark = new Watermark();
    private Jwt jwt = new Jwt();
    private Cors cors = new Cors();

    @Data
    public static class Watermark {
        private boolean onDownload = false;
    }

    @Data
    public static class Jwt {
        private String secret;
        private long expireHours = 12;
    }

    @Data
    public static class Cors {
        private List<String> allowedOrigins = new ArrayList<>();
    }
}
