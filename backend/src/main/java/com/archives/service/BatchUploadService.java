package com.archives.service;

import com.archives.common.BizException;
import com.archives.config.ArchiveProperties;
import com.archives.dto.ArchiveDtos.UploadItemView;
import com.archives.entity.ArchiveDocument;
import com.archives.mapper.ArchiveDocumentMapper;
import com.archives.security.AuthUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class BatchUploadService {
    private final ArchiveService archiveService;
    private final ArchiveProperties properties;
    private final ArchiveDocumentMapper docMapper;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final ConcurrentHashMap<String, BatchJob> jobs = new ConcurrentHashMap<>();

    public record QueuedFile(String name, byte[] bytes) {}

    @Data
    public static class BatchJob {
        private String batchId;
        private String status; // RUNNING / COMPLETED / FAILED
        private int total;
        private int processed;
        private int archived;
        private int duplicate;
        private int failed;
        private String currentFile;
        private LocalDateTime startedAt;
        private LocalDateTime finishedAt;
        private List<UploadItemView> items = new CopyOnWriteArrayList<>();
    }

    public BatchJob startBatchUpload(MultipartFile[] files,
                                     String mode,
                                     String docType,
                                     Long studentId,
                                     String title,
                                     AuthUser operator) {
        if (files == null || files.length == 0) {
            throw new BizException("请至少选择一个文件");
        }
        List<QueuedFile> queue = new ArrayList<>();
        for (MultipartFile mf : files) {
            if (mf == null || mf.isEmpty()) continue;
            String origName = Optional.ofNullable(mf.getOriginalFilename()).orElse("upload.bin");
            byte[] bytes;
            try {
                bytes = mf.getBytes();
            } catch (IOException e) {
                throw new BizException("读取上传文件失败: " + origName);
            }
            if (origName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                var entries = ArchiveService.extractZipEntries(
                        bytes,
                        properties.getMaxZipEntries(),
                        properties.getMaxSingleFileBytes(),
                        properties.getMaxZipTotalBytes()
                );
                for (var entry : entries) {
                    queue.add(new QueuedFile(entry.name(), entry.bytes()));
                }
            } else {
                queue.add(new QueuedFile(origName, bytes));
            }
        }
        if (queue.isEmpty()) {
            throw new BizException("未找到支持的档案文件（JPG/PNG/WEBP/PDF）");
        }

        // 清理超过 20 个历史批次
        if (jobs.size() > 20) {
            jobs.entrySet().stream()
                    .filter(e -> !"RUNNING".equals(e.getValue().getStatus()))
                    .min(Comparator.comparing(e -> e.getValue().getStartedAt()))
                    .ifPresent(e -> jobs.remove(e.getKey()));
        }

        String batchId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        BatchJob job = new BatchJob();
        job.setBatchId(batchId);
        job.setStatus("RUNNING");
        job.setTotal(queue.size());
        job.setStartedAt(LocalDateTime.now());
        jobs.put(batchId, job);

        executor.submit(() -> {
            try {
                for (QueuedFile qf : queue) {
                    job.setCurrentFile(qf.name());
                    try {
                        UploadItemView item = archiveService.processSingleUploadedBytes(
                                qf.bytes(), qf.name(), mode, docType, studentId, title, operator
                        );
                        job.getItems().add(item);
                        if ("ARCHIVED".equals(item.getStatus())) {
                            job.setArchived(job.getArchived() + 1);
                        } else if ("DUPLICATE".equals(item.getStatus())) {
                            job.setDuplicate(job.getDuplicate() + 1);
                        } else {
                            job.setFailed(job.getFailed() + 1);
                        }
                    } catch (Exception e) {
                        log.warn("Batch {} failed on {}: {}", batchId, qf.name(), e.getMessage());
                        UploadItemView fail = new UploadItemView();
                        fail.setOriginalName(qf.name());
                        fail.setStatus("FAILED");
                        fail.setSourceMode(mode);
                        fail.setDocType(docType);
                        fail.setRemark("处理失败: " + e.getMessage());
                        fail.setCreatedAt(LocalDateTime.now());
                        job.getItems().add(fail);
                        job.setFailed(job.getFailed() + 1);
                    } finally {
                        job.setProcessed(job.getProcessed() + 1);
                    }
                }
                job.setCurrentFile(null);
                job.setStatus("COMPLETED");
            } catch (Exception e) {
                log.error("Batch {} aborted", batchId, e);
                job.setStatus("FAILED");
            } finally {
                job.setFinishedAt(LocalDateTime.now());
            }
        });

        return job;
    }

    public BatchJob startBatchRetryPending(AuthUser operator) {
        List<ArchiveDocument> pending = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .in(ArchiveDocument::getStatus, List.of("PENDING", "UNRECOGNIZED", "FAILED"))
                .orderByDesc(ArchiveDocument::getCreatedAt));
        if (pending.isEmpty()) {
            throw new BizException("当前没有待处理或未识别的文件");
        }
        String batchId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        BatchJob job = new BatchJob();
        job.setBatchId(batchId);
        job.setStatus("RUNNING");
        job.setTotal(pending.size());
        job.setStartedAt(LocalDateTime.now());
        jobs.put(batchId, job);

        executor.submit(() -> {
            try {
                for (ArchiveDocument doc : pending) {
                    job.setCurrentFile(doc.getTitle() != null ? doc.getTitle() : ("文档 #" + doc.getId()));
                    try {
                        UploadItemView item = archiveService.recognizeDocument(doc.getId(), operator);
                        job.getItems().add(item);
                        if ("ARCHIVED".equals(item.getStatus())) {
                            job.setArchived(job.getArchived() + 1);
                        } else {
                            job.setFailed(job.getFailed() + 1);
                        }
                    } catch (Exception e) {
                        log.warn("Retry batch {} failed on docId={}: {}", batchId, doc.getId(), e.getMessage());
                        job.setFailed(job.getFailed() + 1);
                    } finally {
                        job.setProcessed(job.getProcessed() + 1);
                    }
                }
                job.setCurrentFile(null);
                job.setStatus("COMPLETED");
            } catch (Exception e) {
                log.error("Retry batch {} aborted", batchId, e);
                job.setStatus("FAILED");
            } finally {
                job.setFinishedAt(LocalDateTime.now());
            }
        });
        return job;
    }

    public BatchJob getBatchStatus(String batchId) {
        BatchJob job = jobs.get(batchId);
        if (job == null) {
            throw new BizException(404, "未找到该批量上传任务（可能服务已重启或已清理）");
        }
        return job;
    }
}
