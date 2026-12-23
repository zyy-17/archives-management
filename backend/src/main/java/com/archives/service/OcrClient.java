package com.archives.service;

import com.archives.config.ArchiveProperties;
import com.archives.dto.OcrResultDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Slf4j
@Service
public class OcrClient {
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public OcrClient(ArchiveProperties properties, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(30, properties.getOcrTimeoutSeconds())));
        this.restClient = RestClient.builder()
                .baseUrl(properties.getOcrServiceUrl())
                .requestFactory(factory)
                .build();
    }

    public OcrResultDto recognizeTranscript(byte[] fileBytes, String filename) {
        ByteArrayResource resource = new ByteArrayResource(fileBytes) {
            @Override
            public String getFilename() {
                return filename == null || filename.isBlank() ? "upload.jpg" : filename;
            }
        };

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", resource);

        try {
            String rawJson = restClient.post()
                    .uri("/ocr/transcript")
                    .header(HttpHeaders.CONNECTION, "close")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("OCR 服务返回空响应");
            }
            return objectMapper.readValue(rawJson, OcrResultDto.class);
        } catch (Exception e) {
            log.warn("OCR service call failed for {}: {}", filename, e.getMessage());
            throw new IllegalStateException("本地 OCR 服务不可用或识别超时: " + e.getMessage(), e);
        }
    }
}
