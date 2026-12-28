package com.archives.controller;

import com.archives.common.Result;
import com.archives.dto.ArchiveDtos.*;
import com.archives.security.AuthUser;
import com.archives.service.ArchiveService;
import com.archives.service.BatchUploadService;
import com.archives.service.BatchUploadService.BatchJob;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ArchiveController {
    private final ArchiveService archiveService;
    private final BatchUploadService batchUploadService;

    @PostMapping("/file/upload")
    public Result<List<UploadItemView>> upload(@RequestParam("files") MultipartFile[] files,
                                               @RequestParam(defaultValue = "AUTO_OCR") String mode,
                                               @RequestParam(defaultValue = "TRANSCRIPT") String docType,
                                               @RequestParam(required = false) Long studentId,
                                               @RequestParam(required = false) String title,
                                               @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.uploadFiles(files, mode, docType, studentId, title, user));
    }

    @PostMapping("/file/upload/async")
    public Result<BatchJob> uploadAsync(@RequestParam("files") MultipartFile[] files,
                                        @RequestParam(defaultValue = "AUTO_OCR") String mode,
                                        @RequestParam(defaultValue = "TRANSCRIPT") String docType,
                                        @RequestParam(required = false) Long studentId,
                                        @RequestParam(required = false) String title,
                                        @AuthenticationPrincipal AuthUser user) {
        return Result.ok(batchUploadService.startBatchUpload(files, mode, docType, studentId, title, user));
    }

    @GetMapping("/file/upload/batch/{batchId}")
    public Result<BatchJob> getBatchStatus(@PathVariable String batchId) {
        return Result.ok(batchUploadService.getBatchStatus(batchId));
    }

    @GetMapping("/file/uploads")
    public Result<List<UploadItemView>> listUploads(@RequestParam(required = false) String status) {
        return Result.ok(archiveService.listUploads(status));
    }

    @PostMapping("/file/uploads/recognize-pending")
    public Result<BatchJob> recognizePending(@AuthenticationPrincipal AuthUser user) {
        return Result.ok(batchUploadService.startBatchRetryPending(user));
    }

    @PostMapping("/file/uploads/{docId}/recognize")
    public Result<UploadItemView> recognize(@PathVariable Long docId,
                                            @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.recognizeDocument(docId, user));
    }

    @PostMapping("/file/uploads/{docId}/assign")
    public Result<UploadItemView> assign(@PathVariable Long docId,
                                         @RequestBody AssignUploadRequest req,
                                         @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.assignDocument(docId, req, user));
    }

    @GetMapping("/document/user/list")
    public Result<Map<String, Object>> userList(@AuthenticationPrincipal AuthUser user,
                                                @RequestParam(defaultValue = "1") int pageNum,
                                                @RequestParam(defaultValue = "10") int pageSize,
                                                @RequestParam(required = false) String keyword) {
        return Result.ok(archiveService.pageUserDocuments(user, pageNum, pageSize, keyword));
    }

    @GetMapping("/document/detail/{docId}")
    public Result<DocumentDetailView> detail(@PathVariable Long docId,
                                             @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.getDocumentDetail(docId, user));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/document/{docId}/llm-review")
    public Result<Map<String, Object>> llmReview(@PathVariable Long docId) {
        return Result.ok(archiveService.llmReviewDocument(docId));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/document/{docId}/proofread")
    public Result<DocumentDetailView> proofread(@PathVariable Long docId,
                                                @Valid @RequestBody ProofreadRequest req,
                                                @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.proofreadDocument(docId, req, user));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/document/{docId}")
    public Result<Void> deleteDoc(@PathVariable Long docId,
                                  @AuthenticationPrincipal AuthUser user) {
        archiveService.deleteDocument(docId, user);
        return Result.ok();
    }

    @GetMapping("/file/{fileId}/verify")
    public Result<FileVerifyResult> verifyFile(@PathVariable Long fileId,
                                               @AuthenticationPrincipal AuthUser user) {
        return Result.ok(archiveService.verifyFileIntegrity(fileId, user));
    }

    @GetMapping("/file/preview/{fileId}")
    public ResponseEntity<byte[]> preview(@PathVariable Long fileId,
                                          @AuthenticationPrincipal AuthUser user) {
        var bin = archiveService.loadFileForUser(fileId, user, false);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, bin.mimeType())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=300")
                .body(bin.bytes());
    }

    @GetMapping("/file/download/{fileId}")
    public ResponseEntity<byte[]> download(@PathVariable Long fileId,
                                           @AuthenticationPrincipal AuthUser user) {
        var bin = archiveService.loadFileForUser(fileId, user, true);
        ContentDisposition cd = ContentDisposition.attachment()
                .filename(bin.filename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
                .header("X-Content-Type-Options", "nosniff")
                .body(bin.bytes());
    }
}
