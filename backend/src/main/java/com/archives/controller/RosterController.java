package com.archives.controller;

import com.archives.common.Result;
import com.archives.service.RosterService;
import com.archives.service.RosterService.RosterCheckResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/roster")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class RosterController {
    private final RosterService rosterService;

    @PostMapping("/check")
    public Result<RosterCheckResult> check(@RequestParam("file") MultipartFile file) {
        return Result.ok(rosterService.checkRosterCsv(file));
    }

    @PostMapping("/export-missing")
    public ResponseEntity<byte[]> exportMissing(@RequestParam("file") MultipartFile file) throws IOException {
        RosterCheckResult check = rosterService.checkRosterCsv(file);
        byte[] xlsx = rosterService.exportMissingExcel(check);
        ContentDisposition cd = ContentDisposition.attachment()
                .filename("花名册核对与缺交清单.xlsx", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
                .body(xlsx);
    }
}
