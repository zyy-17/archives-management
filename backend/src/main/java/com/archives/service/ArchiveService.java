package com.archives.service;

import com.archives.common.BizException;
import com.archives.config.ArchiveProperties;
import com.archives.dto.ArchiveDtos.*;
import com.archives.dto.OcrResultDto;
import com.archives.entity.ArchiveDocument;
import com.archives.entity.ArchiveFile;
import com.archives.entity.StudentCourse;
import com.archives.entity.StudentProfile;
import com.archives.entity.SysUser;
import com.archives.mapper.ArchiveDocumentMapper;
import com.archives.mapper.ArchiveFileMapper;
import com.archives.mapper.StudentCourseMapper;
import com.archives.mapper.StudentProfileMapper;
import com.archives.mapper.SysUserMapper;
import com.archives.security.AuthUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class ArchiveService {
    private static final DateTimeFormatter WATERMARK_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Set<String> VALID_DOC_TYPES = Set.of("TRANSCRIPT", "SUPPLEMENT", "OTHER");
    private static final int MAX_EXPORT_COUNT = 200;

    private final SysUserMapper userMapper;
    private final StudentProfileMapper studentMapper;
    private final ArchiveDocumentMapper docMapper;
    private final ArchiveFileMapper fileMapper;
    private final StudentCourseMapper courseMapper;
    private final FileStorageService storageService;
    private final OcrClient ocrClient;
    private final ArchiveProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;
    private final ExcelExportService excelExportService;

    // ====================== 上传与 OCR 归档（含 SHA-256 重复拦截） ======================

    public List<UploadItemView> uploadFiles(MultipartFile[] files,
                                            String mode,
                                            String docType,
                                            Long studentId,
                                            String title,
                                            AuthUser operator) {
        if (files == null || files.length == 0) {
            throw new BizException("请至少选择一个文件");
        }
        String normalizedMode = "MANUAL".equalsIgnoreCase(mode) ? "MANUAL" : "AUTO_OCR";
        String normalizedType = normalizeDocType(docType);

        StudentProfile targetStudent = null;
        if ("MANUAL".equals(normalizedMode)) {
            if (studentId == null) {
                throw new BizException("指定学生上传模式下必须选择目标学生");
            }
            targetStudent = studentMapper.selectById(studentId);
            if (targetStudent == null) {
                throw new BizException(404, "指定的学生不存在");
            }
        }

        List<UploadItemView> results = new ArrayList<>();
        for (MultipartFile mf : files) {
            if (mf == null || mf.isEmpty()) continue;
            String origName = Optional.ofNullable(mf.getOriginalFilename()).orElse("upload.bin");
            String ext = storageService.extractExt(origName);
            if ("zip".equals(ext)) {
                results.addAll(handleZipUpload(mf, normalizedMode, normalizedType, targetStudent, title, operator));
            } else {
                try {
                    byte[] bytes = mf.getBytes();
                    results.add(handleSingleFile(bytes, origName, normalizedMode, normalizedType, targetStudent, title, operator));
                } catch (IOException e) {
                    throw new BizException("读取上传文件失败: " + origName);
                }
            }
        }
        return results;
    }

    public record ExtractedZipEntry(String name, byte[] bytes) {}

    public static List<ExtractedZipEntry> extractZipEntries(byte[] zipBytes,
                                                              int maxEntries,
                                                              long maxSingleBytes,
                                                              long maxTotalBytes) {
        try {
            return extractZipEntriesWithCharset(zipBytes, StandardCharsets.UTF_8, maxEntries, maxSingleBytes, maxTotalBytes);
        } catch (IllegalArgumentException | ZipException utf8Ex) {
            log.info("ZIP read failed with UTF-8 ({}), retrying with GBK", utf8Ex.getMessage());
            try {
                return extractZipEntriesWithCharset(zipBytes, Charset.forName("GBK"), maxEntries, maxSingleBytes, maxTotalBytes);
            } catch (IllegalArgumentException | ZipException gbkEx) {
                throw new BizException("ZIP 文件解析失败或文件名编码无法识别，请使用 UTF-8 或 GBK 重新压缩后上传");
            }
        }
    }

    private static List<ExtractedZipEntry> extractZipEntriesWithCharset(byte[] zipBytes,
                                                                        Charset charset,
                                                                        int maxEntries,
                                                                        long maxSingleBytes,
                                                                        long maxTotalBytes) throws ZipException {
        List<ExtractedZipEntry> entries = new ArrayList<>();
        int entryCount = 0;
        long totalBytes = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), charset)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String rawName = entry.getName();
                if (rawName.startsWith("__MACOSX/") || rawName.endsWith(".DS_Store")) continue;

                entryCount++;
                if (entryCount > maxEntries) {
                    throw new BizException("ZIP 内文件数量超过上限（最多 " + maxEntries + " 个）");
                }
                String safeName = FileStorageService.sanitizeZipEntryName(rawName);
                int dot = safeName.lastIndexOf('.');
                String ext = dot < 0 ? "" : safeName.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (!FileStorageService.ALLOWED_EXTS.contains(ext)) {
                    log.debug("Skip unsupported file in zip: {}", safeName);
                    continue;
                }
                byte[] bytes;
                try {
                    bytes = FileStorageService.readLimited(zis, maxSingleBytes, safeName);
                } catch (ZipException ze) {
                    log.warn("Skip corrupted zip entry {}: {}", safeName, ze.getMessage());
                    continue;
                }
                totalBytes += bytes.length;
                if (totalBytes > maxTotalBytes) {
                    throw new BizException("ZIP 解压总大小超过限制");
                }
                entries.add(new ExtractedZipEntry(safeName, bytes));
            }
        } catch (BizException | IllegalArgumentException | ZipException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("ZIP 文件解析失败: " + e.getMessage());
        }
        return entries;
    }

    private List<UploadItemView> handleZipUpload(MultipartFile zipFile,
                                                 String mode,
                                                 String docType,
                                                 StudentProfile targetStudent,
                                                 String title,
                                                 AuthUser operator) {
        byte[] zipBytes;
        try {
            zipBytes = zipFile.getBytes();
        } catch (IOException e) {
            throw new BizException("读取 ZIP 文件失败: " + e.getMessage());
        }
        List<ExtractedZipEntry> entries = extractZipEntries(
                zipBytes,
                properties.getMaxZipEntries(),
                properties.getMaxSingleFileBytes(),
                properties.getMaxZipTotalBytes()
        );
        if (entries.isEmpty()) {
            throw new BizException("ZIP 中未找到支持的档案文件（JPG/PNG/WEBP/PDF）");
        }

        List<UploadItemView> out = new ArrayList<>();
        for (ExtractedZipEntry entry : entries) {
            try {
                out.add(handleSingleFile(entry.bytes(), entry.name(), mode, docType, targetStudent, title, operator));
            } catch (Exception e) {
                log.warn("Failed processing zip entry {}: {}", entry.name(), e.getMessage());
                UploadItemView failed = new UploadItemView();
                failed.setOriginalName(entry.name());
                failed.setStatus("FAILED");
                failed.setSourceMode(mode);
                failed.setDocType(docType);
                failed.setRemark(truncate("处理失败: " + e.getMessage(), 480));
                failed.setCreatedAt(LocalDateTime.now());
                out.add(failed);
            }
        }
        return out;
    }

    public UploadItemView processSingleUploadedBytes(byte[] bytes,
                                                     String origName,
                                                     String mode,
                                                     String docType,
                                                     Long studentId,
                                                     String title,
                                                     AuthUser operator) {
        String normalizedMode = "MANUAL".equalsIgnoreCase(mode) ? "MANUAL" : "AUTO_OCR";
        String normalizedType = normalizeDocType(docType);
        StudentProfile targetStudent = null;
        if ("MANUAL".equals(normalizedMode)) {
            if (studentId == null) {
                throw new BizException("指定学生上传模式下必须选择目标学生");
            }
            targetStudent = studentMapper.selectById(studentId);
            if (targetStudent == null) {
                throw new BizException(404, "指定的学生不存在");
            }
        }
        return handleSingleFile(bytes, origName, normalizedMode, normalizedType, targetStudent, title, operator);
    }

    private UploadItemView handleSingleFile(byte[] bytes,
                                            String originalName,
                                            String mode,
                                            String docType,
                                            StudentProfile targetStudent,
                                            String customTitle,
                                            AuthUser operator) {
        // 存盘前计算 SHA-256，命中库内已有文件直接拦截跳过
        String sha256 = FileStorageService.sha256Hex(bytes);
        ArchiveFile existingFile = fileMapper.selectOne(new LambdaQueryWrapper<ArchiveFile>()
                .eq(ArchiveFile::getSha256, sha256)
                .last("LIMIT 1"));
        if (existingFile != null) {
            ArchiveDocument existingDoc = docMapper.selectById(existingFile.getDocumentId());
            StudentProfile existingStudent = (existingDoc != null && existingDoc.getStudentId() != null)
                    ? studentMapper.selectById(existingDoc.getStudentId()) : null;
            String ownerDesc = existingStudent != null
                    ? String.format("学号 %s（%s）", existingStudent.getStudentNo(), existingStudent.getName())
                    : String.format("文档 #%s", existingFile.getDocumentId());
            String remark = "文件重复：与库中 " + ownerDesc + " 的档案文件（SHA-256 一致）完全相同，已拦截入库";
            auditLogService.record(operator, "UPLOAD_DUPLICATE", "FILE", String.valueOf(existingFile.getId()),
                    originalName + " -> " + remark, "BLOCKED");

            UploadItemView dup = new UploadItemView();
            dup.setDocId(existingDoc == null ? null : existingDoc.getId());
            dup.setFileId(existingFile.getId());
            dup.setOriginalName(originalName);
            dup.setStatus("DUPLICATE");
            dup.setSourceMode(mode);
            dup.setDocType(docType);
            dup.setRemark(remark);
            dup.setCreatedAt(LocalDateTime.now());
            if (existingStudent != null) {
                dup.setStudentId(existingStudent.getId());
                dup.setStudentNo(existingStudent.getStudentNo());
                dup.setStudentName(existingStudent.getName());
                dup.setArchiveCode(existingStudent.getArchiveCode());
            }
            return dup;
        }

        var stored = storageService.saveBytes(bytes, originalName);
        String docTitle = (customTitle != null && !customTitle.isBlank()) ? customTitle.trim() : defaultTitle(docType);

        ArchiveDocument doc = new ArchiveDocument();
        doc.setDocType(docType);
        doc.setTitle(docTitle);
        doc.setSourceMode(mode);
        doc.setUploadedBy(operator.id());
        doc.setVersionNo(1);
        doc.setIsLatest(1);
        doc.setStatus("PENDING");
        docMapper.insert(doc);

        ArchiveFile file = new ArchiveFile();
        file.setDocumentId(doc.getId());
        file.setOriginalName(originalName);
        file.setDisplayName(originalName);
        file.setStoragePath(stored.relativePath());
        file.setMimeType(stored.mimeType());
        file.setExt(stored.ext());
        file.setFileSize(stored.size());
        file.setSha256(stored.sha256());
        file.setSortOrder(1);
        fileMapper.insert(file);

        if ("MANUAL".equals(mode) && targetStudent != null) {
            archiveToStudent(doc, file, targetStudent, "手动指定学生归档");
        } else {
            runOcrAndArchive(doc, file, bytes);
        }
        StudentProfile resolved = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        auditLogService.record(operator, "UPLOAD", "DOCUMENT", String.valueOf(doc.getId()),
                originalName + "（" + mode + " / " + doc.getStatus()
                        + (resolved == null ? "" : " -> " + resolved.getStudentNo() + " " + resolved.getName()) + "）",
                "ARCHIVED".equals(doc.getStatus()) ? "SUCCESS" : "FAIL");
        return toUploadItemView(doc, file, resolved);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> llmReviewDocument(Long docId) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案记录不存在");
        if (isBlank(doc.getOcrRawJson())) {
            throw new BizException("该档案暂无 OCR 原始文本行，请先执行 OCR 识别");
        }
        List<String> lines = new ArrayList<>();
        try {
            Map<String, Object> raw = objectMapper.readValue(doc.getOcrRawJson(), Map.class);
            Object h = raw.get("rawHeaderLines");
            Object s = raw.get("rawSummaryLines");
            if (h instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null && !item.toString().isBlank()) lines.add(item.toString());
                }
            }
            if (s instanceof List<?> list) {
                for (Object item : list) {
                    if (item != null && !item.toString().isBlank()) lines.add(item.toString());
                }
            }
        } catch (Exception e) {
            throw new BizException("解析 OCR 原始文本失败: " + e.getMessage());
        }
        if (lines.isEmpty()) {
            throw new BizException("该档案 OCR 原始文本为空，无法执行 DeepSeek 复核");
        }
        return ocrClient.llmParseLines(lines);
    }

    public UploadItemView recognizeDocument(Long docId, AuthUser operator) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案记录不存在");
        ArchiveFile file = getFirstFile(docId);
        if (file == null) throw new BizException(404, "未找到关联物理文件");
        byte[] bytes = storageService.readBytes(file.getStoragePath());
        runOcrAndArchive(doc, file, bytes);
        StudentProfile student = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        auditLogService.record(operator, "OCR_RETRY", "DOCUMENT", String.valueOf(docId),
                file.getOriginalName() + " -> " + doc.getStatus(),
                "ARCHIVED".equals(doc.getStatus()) ? "SUCCESS" : "FAIL");
        return toUploadItemView(doc, file, student);
    }

    private void runOcrAndArchive(ArchiveDocument doc, ArchiveFile file, byte[] bytes) {
        doc.setStatus("RECOGNIZING");
        docMapper.updateById(doc);
        try {
            OcrResultDto ocr = ocrClient.recognizeTranscript(bytes, file.getOriginalName());
            doc.setOcrRawJson(objectMapper.writeValueAsString(ocr));
            doc.setOcrConfidence(ocr.getConfidence());

            var parsed = ocr.getParsed();
            if (!ocr.isOk() || parsed == null || isBlank(parsed.getStudentNo()) || isBlank(parsed.getName())) {
                doc.setStatus("UNRECOGNIZED");
                String warn = (ocr.getWarnings() == null || ocr.getWarnings().isEmpty())
                        ? "未完整识别出学号和姓名，请人工核对或指定学生"
                        : String.join("；", ocr.getWarnings());
                doc.setRemark(truncate(warn, 480));
                docMapper.updateById(doc);
                return;
            }

            StudentProfile student = upsertStudentFromOcr(parsed);
            saveCoursesFromOcr(doc.getId(), student.getId(), ocr.getCourses());
            String note = "OCR 自动识别归档（" + ocr.getStrategy() + ", " + ocr.getElapsedMs() + "ms）";
            if (ocr.getCrossValidation() != null && ocr.getCrossValidation().getCourseCount() != null
                    && ocr.getCrossValidation().getCourseCount() > 0) {
                note += "；" + ocr.getCrossValidation().getCourseCount() + " 门课程";
            }
            if (ocr.getWarnings() != null && !ocr.getWarnings().isEmpty()) {
                note += "；" + String.join("；", ocr.getWarnings());
            }
            archiveToStudent(doc, file, student, truncate(note, 480));
        } catch (Exception e) {
            log.warn("OCR processing failed for docId={}: {}", doc.getId(), e.getMessage());
            doc.setStatus("FAILED");
            doc.setRemark(truncate("OCR 失败: " + e.getMessage(), 480));
            docMapper.updateById(doc);
        }
    }

    private void saveCoursesFromOcr(Long docId, Long studentId, List<OcrResultDto.CourseItem> courses) {
        if (docId == null || courses == null || courses.isEmpty()) return;
        courseMapper.delete(new LambdaQueryWrapper<StudentCourse>().eq(StudentCourse::getDocumentId, docId));
        for (OcrResultDto.CourseItem item : courses) {
            if (item == null || isBlank(item.getCourseName())) continue;
            StudentCourse c = new StudentCourse();
            c.setDocumentId(docId);
            c.setStudentId(studentId);
            c.setTerm(defaultStr(item.getTerm(), ""));
            c.setCourseName(truncate(item.getCourseName(), 120));
            c.setCredit(item.getCredit());
            c.setCourseType(defaultStr(item.getCourseType(), ""));
            c.setScore(defaultStr(item.getScore(), ""));
            c.setMakeupScore(item.getMakeupScore());
            c.setStatus(defaultStr(item.getStatus(), "正常"));
            c.setConfidence(item.getConfidence());
            courseMapper.insert(c);
        }
    }

    @Transactional
    protected StudentProfile upsertStudentFromOcr(OcrResultDto.ParsedFields p) {
        String sno = p.getStudentNo().trim();
        StudentProfile s = studentMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                .eq(StudentProfile::getStudentNo, sno));
        if (s == null) {
            s = new StudentProfile();
            s.setStudentNo(sno);
            s.setArchiveCode("ARC-" + sno);
            s.setName(defaultStr(p.getName(), sno));
            applyParsedFields(s, p);
            ensureStudentUser(s);
            s.setArchiveComplete(isComplete(s) ? 1 : 0);
            studentMapper.insert(s);
        } else {
            applyParsedFields(s, p);
            if (s.getUserId() == null) {
                ensureStudentUser(s);
            } else if (!isBlank(s.getName())) {
                SysUser u = userMapper.selectById(s.getUserId());
                if (u != null && !s.getName().equals(u.getRealName())) {
                    u.setRealName(s.getName());
                    userMapper.updateById(u);
                }
            }
            s.setArchiveComplete(isComplete(s) ? 1 : 0);
            studentMapper.updateById(s);
        }
        return s;
    }

    private void ensureStudentUser(StudentProfile s) {
        SysUser user = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, s.getStudentNo()));
        if (user == null) {
            user = new SysUser();
            user.setUsername(s.getStudentNo());
            user.setPasswordHash(passwordEncoder.encode(s.getStudentNo()));
            user.setRealName(defaultStr(s.getName(), s.getStudentNo()));
            user.setRole("STUDENT");
            user.setMustChangePwd(1);
            user.setStatus(1);
            user.setTokenVersion(1);
            userMapper.insert(user);
        }
        s.setUserId(user.getId());
    }

    @Transactional
    protected void archiveToStudent(ArchiveDocument doc, ArchiveFile file, StudentProfile student, String remark) {
        List<ArchiveDocument> siblings = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .eq(ArchiveDocument::getStudentId, student.getId())
                .eq(ArchiveDocument::getDocType, doc.getDocType())
                .ne(ArchiveDocument::getId, doc.getId())
                .eq(ArchiveDocument::getStatus, "ARCHIVED"));

        int nextVer = siblings.stream()
                .mapToInt(d -> d.getVersionNo() == null ? 1 : d.getVersionNo())
                .max()
                .orElse(0) + 1;

        if (!siblings.isEmpty()) {
            docMapper.update(null, new LambdaUpdateWrapper<ArchiveDocument>()
                    .eq(ArchiveDocument::getStudentId, student.getId())
                    .eq(ArchiveDocument::getDocType, doc.getDocType())
                    .ne(ArchiveDocument::getId, doc.getId())
                    .set(ArchiveDocument::getIsLatest, 0));
        }

        doc.setStudentId(student.getId());
        doc.setArchiveCode(student.getArchiveCode());
        doc.setVersionNo(nextVer);
        doc.setIsLatest(1);
        doc.setStatus("ARCHIVED");
        doc.setRemark(remark);
        doc.setArchivedAt(LocalDateTime.now());
        docMapper.updateById(doc);

        String displayName = String.format("%s-%s-%04d.%s",
                student.getStudentNo(),
                sanitizeFileName(defaultStr(student.getName(), "学生")),
                nextVer,
                file.getExt());
        file.setDisplayName(displayName);
        fileMapper.updateById(file);

        // 显式刷新学生档案更新时间，确保老学生补充上传/新传档案后排到列表最前
        studentMapper.update(null, new LambdaUpdateWrapper<StudentProfile>()
                .eq(StudentProfile::getId, student.getId())
                .set(StudentProfile::getUpdatedAt, LocalDateTime.now()));
    }

    @Transactional
    public UploadItemView assignDocument(Long docId, AssignUploadRequest req, AuthUser operator) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案记录不存在");
        ArchiveFile file = getFirstFile(docId);
        if (file == null) throw new BizException(404, "未找到关联物理文件");

        StudentProfile student;
        if (req.getStudentId() != null) {
            student = studentMapper.selectById(req.getStudentId());
            if (student == null) throw new BizException(404, "目标学生不存在");
        } else {
            if (isBlank(req.getStudentNo()) || isBlank(req.getName())) {
                throw new BizException("请选择已有学生，或填写学号与姓名以新建学生档案");
            }
            OcrResultDto.ParsedFields p = new OcrResultDto.ParsedFields();
            p.setStudentNo(req.getStudentNo().trim());
            p.setName(req.getName().trim());
            p.setGender(req.getGender());
            p.setCollege(req.getCollege());
            p.setMajor(req.getMajor());
            p.setClassName(req.getClassName());
            p.setEnrollmentDate(req.getEnrollmentDate() == null ? null : req.getEnrollmentDate().toString());
            p.setDuration(req.getDuration());
            student = upsertStudentFromOcr(p);
        }

        if (!isBlank(req.getDocType())) doc.setDocType(normalizeDocType(req.getDocType()));
        if (!isBlank(req.getTitle())) doc.setTitle(req.getTitle().trim());
        archiveToStudent(doc, file, student, "人工指定归档");
        auditLogService.record(operator, "ASSIGN", "DOCUMENT", String.valueOf(docId),
                "手动指定归档至 " + student.getStudentNo() + " " + student.getName(), "SUCCESS");
        return toUploadItemView(doc, file, student);
    }

    public List<UploadItemView> listUploads(String status) {
        LambdaQueryWrapper<ArchiveDocument> qw = new LambdaQueryWrapper<ArchiveDocument>()
                .orderByDesc(ArchiveDocument::getCreatedAt)
                .last("LIMIT 120");
        if (!isBlank(status)) {
            qw.eq(ArchiveDocument::getStatus, status.trim().toUpperCase());
        }
        List<ArchiveDocument> docs = docMapper.selectList(qw);
        if (docs.isEmpty()) return List.of();

        Set<Long> studentIds = docs.stream().map(ArchiveDocument::getStudentId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, StudentProfile> studentMap = studentIds.isEmpty() ? Map.of()
                : studentMapper.selectByIds(studentIds).stream().collect(Collectors.toMap(StudentProfile::getId, s -> s));

        List<Long> docIds = docs.stream().map(ArchiveDocument::getId).toList();
        Map<Long, ArchiveFile> firstFileMap = fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                        .in(ArchiveFile::getDocumentId, docIds)
                        .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId))
                .stream().collect(Collectors.toMap(ArchiveFile::getDocumentId, f -> f, (a, b) -> a));

        return docs.stream()
                .map(d -> toUploadItemView(d, firstFileMap.get(d.getId()), studentMap.get(d.getStudentId())))
                .toList();
    }

    // ====================== 高级筛选查询与批量导出 ======================

    private LambdaQueryWrapper<StudentProfile> buildStudentQuery(String college,
                                                                 String major,
                                                                 String className,
                                                                 Integer enrollYear,
                                                                 BigDecimal minGpa,
                                                                 BigDecimal maxGpa,
                                                                 String cet4Status,
                                                                 String cet6Status,
                                                                 String keyword,
                                                                 Integer complete,
                                                                 List<Long> studentIds) {
        LambdaQueryWrapper<StudentProfile> qw = new LambdaQueryWrapper<StudentProfile>()
                .orderByDesc(StudentProfile::getUpdatedAt, StudentProfile::getId);
        if (studentIds != null && !studentIds.isEmpty()) {
            qw.in(StudentProfile::getId, studentIds);
            return qw;
        }
        if (!isBlank(college)) qw.eq(StudentProfile::getCollege, college.trim());
        if (!isBlank(major)) qw.eq(StudentProfile::getMajor, major.trim());
        if (!isBlank(className)) qw.eq(StudentProfile::getClassName, className.trim());
        if (complete != null) qw.eq(StudentProfile::getArchiveComplete, complete);
        if (enrollYear != null) {
            qw.ge(StudentProfile::getEnrollmentDate, LocalDate.of(enrollYear, 1, 1))
              .le(StudentProfile::getEnrollmentDate, LocalDate.of(enrollYear, 12, 31));
        }
        if (minGpa != null) qw.ge(StudentProfile::getGpa, minGpa);
        if (maxGpa != null) qw.le(StudentProfile::getGpa, maxGpa);
        if ("PASSED".equalsIgnoreCase(cet4Status)) {
            qw.ge(StudentProfile::getCet4Score, 425);
        } else if ("NOT_PASSED".equalsIgnoreCase(cet4Status)) {
            qw.and(w -> w.isNull(StudentProfile::getCet4Score).or().lt(StudentProfile::getCet4Score, 425));
        }
        if ("PASSED".equalsIgnoreCase(cet6Status)) {
            qw.ge(StudentProfile::getCet6Score, 425);
        } else if ("NOT_PASSED".equalsIgnoreCase(cet6Status)) {
            qw.and(w -> w.isNull(StudentProfile::getCet6Score).or().lt(StudentProfile::getCet6Score, 425));
        }
        if (!isBlank(keyword)) {
            String kw = keyword.trim();
            qw.and(w -> w.like(StudentProfile::getName, kw)
                    .or().like(StudentProfile::getStudentNo, kw)
                    .or().like(StudentProfile::getArchiveCode, kw));
        }
        return qw;
    }

    public Map<String, Object> pageStudentRecords(int pageNum,
                                                  int pageSize,
                                                  String college,
                                                  String major,
                                                  String className,
                                                  Integer enrollYear,
                                                  BigDecimal minGpa,
                                                  BigDecimal maxGpa,
                                                  String cet4Status,
                                                  String cet6Status,
                                                  String keyword,
                                                  Integer complete) {
        LambdaQueryWrapper<StudentProfile> qw = buildStudentQuery(
                college, major, className, enrollYear, minGpa, maxGpa,
                cet4Status, cet6Status, keyword, complete, null
        );
        Page<StudentProfile> page = studentMapper.selectPage(
                new Page<>(Math.max(1, pageNum), Math.min(200, Math.max(1, pageSize))), qw);
        List<StudentRecordItem> items = buildStudentRecordItems(page.getRecords());
        return Map.of("records", items, "total", page.getTotal(), "pageNum", page.getCurrent(), "pageSize", page.getSize());
    }

    public byte[] exportStudentsExcel(String college,
                                      String major,
                                      String className,
                                      Integer enrollYear,
                                      BigDecimal minGpa,
                                      BigDecimal maxGpa,
                                      String cet4Status,
                                      String cet6Status,
                                      String keyword,
                                      Integer complete,
                                      List<Long> studentIds,
                                      AuthUser operator) {
        LambdaQueryWrapper<StudentProfile> qw = buildStudentQuery(
                college, major, className, enrollYear, minGpa, maxGpa,
                cet4Status, cet6Status, keyword, complete, studentIds
        );
        List<StudentProfile> students = studentMapper.selectList(qw);
        if (students.isEmpty()) {
            throw new BizException("当前筛选条件下没有可导出的学生档案");
        }
        List<StudentRecordItem> items = buildStudentRecordItems(students);
        try {
            byte[] bytes = excelExportService.exportStudentSummary(items);
            auditLogService.record(operator, "EXPORT_EXCEL", "STUDENT", "BATCH",
                    "导出学生档案汇总 Excel（共 " + items.size() + " 人）", "SUCCESS");
            return bytes;
        } catch (IOException e) {
            throw new BizException(500, "导出 Excel 失败: " + e.getMessage());
        }
    }

    public byte[] exportStudentsZip(String college,
                                    String major,
                                    String className,
                                    Integer enrollYear,
                                    BigDecimal minGpa,
                                    BigDecimal maxGpa,
                                    String cet4Status,
                                    String cet6Status,
                                    String keyword,
                                    Integer complete,
                                    List<Long> studentIds,
                                    AuthUser operator) {
        LambdaQueryWrapper<StudentProfile> qw = buildStudentQuery(
                college, major, className, enrollYear, minGpa, maxGpa,
                cet4Status, cet6Status, keyword, complete, studentIds
        );
        List<StudentProfile> students = studentMapper.selectList(qw);
        if (students.isEmpty()) {
            throw new BizException("当前筛选条件下没有可导出的学生档案");
        }
        if (students.size() > MAX_EXPORT_COUNT) {
            throw new BizException("单次最多批量导出 " + MAX_EXPORT_COUNT + " 名学生的原件，请缩小筛选范围");
        }

        List<Long> sids = students.stream().map(StudentProfile::getId).toList();
        Map<Long, StudentProfile> sMap = students.stream().collect(Collectors.toMap(StudentProfile::getId, s -> s));
        List<ArchiveDocument> docs = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .in(ArchiveDocument::getStudentId, sids)
                .eq(ArchiveDocument::getStatus, "ARCHIVED")
                .orderByAsc(ArchiveDocument::getStudentId, ArchiveDocument::getId));
        if (docs.isEmpty()) {
            throw new BizException("当前筛选的学生暂无已归档原件");
        }

        List<Long> docIds = docs.stream().map(ArchiveDocument::getId).toList();
        Map<Long, List<ArchiveFile>> filesByDoc = fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                        .in(ArchiveFile::getDocumentId, docIds)
                        .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId))
                .stream().collect(Collectors.groupingBy(ArchiveFile::getDocumentId));

        Set<String> usedNames = new HashSet<>();
        int count = 0;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos)) {
            for (ArchiveDocument doc : docs) {
                StudentProfile s = sMap.get(doc.getStudentId());
                if (s == null) continue;
                String typeName = switch (doc.getDocType()) {
                    case "TRANSCRIPT" -> "成绩单";
                    case "SUPPLEMENT" -> "补充证明";
                    default -> "档案材料";
                };
                for (ArchiveFile f : filesByDoc.getOrDefault(doc.getId(), List.of())) {
                    String base = String.format("%s-%s-%s-%s",
                            sanitizeFileName(s.getStudentNo()),
                            sanitizeFileName(defaultStr(s.getName(), "学生")),
                            sanitizeFileName(defaultStr(s.getCollege(), "未分类学院")),
                            typeName);
                    String entryName = base + "." + f.getExt();
                    int seq = 2;
                    while (usedNames.contains(entryName)) {
                        entryName = base + "-" + seq++ + "." + f.getExt();
                    }
                    usedNames.add(entryName);

                    byte[] fileBytes = storageService.readBytes(f.getStoragePath());
                    zos.putNextEntry(new ZipEntry(entryName));
                    zos.write(fileBytes);
                    zos.closeEntry();
                    count++;
                }
            }
            zos.finish();
            auditLogService.record(operator, "EXPORT_ZIP", "DOCUMENT", "BATCH",
                    "批量导出规范命名档案 ZIP（" + students.size() + " 人 / " + count + " 份文件）", "SUCCESS");
            return baos.toByteArray();
        } catch (IOException e) {
            throw new BizException(500, "打包 ZIP 失败: " + e.getMessage());
        }
    }

    private List<StudentRecordItem> buildStudentRecordItems(List<StudentProfile> students) {
        if (students.isEmpty()) return List.of();
        List<Long> sids = students.stream().map(StudentProfile::getId).toList();
        List<ArchiveDocument> docs = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .in(ArchiveDocument::getStudentId, sids)
                .orderByDesc(ArchiveDocument::getIsLatest, ArchiveDocument::getArchivedAt, ArchiveDocument::getId));
        Map<Long, List<ArchiveDocument>> docsByStudent = docs.stream().collect(Collectors.groupingBy(ArchiveDocument::getStudentId));

        List<Long> docIds = docs.stream().map(ArchiveDocument::getId).toList();
        Map<Long, List<ArchiveFile>> filesByDoc = docIds.isEmpty() ? Map.of()
                : fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                        .in(ArchiveFile::getDocumentId, docIds)
                        .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId))
                .stream().collect(Collectors.groupingBy(ArchiveFile::getDocumentId));

        List<StudentRecordItem> items = new ArrayList<>();
        for (StudentProfile s : students) {
            List<ArchiveDocument> sDocs = docsByStudent.getOrDefault(s.getId(), List.of());
            ArchiveDocument latest = sDocs.stream()
                    .filter(d -> "TRANSCRIPT".equals(d.getDocType()) && Integer.valueOf(1).equals(d.getIsLatest()))
                    .findFirst()
                    .orElse(sDocs.isEmpty() ? null : sDocs.get(0));
            int totalFiles = sDocs.stream().mapToInt(d -> filesByDoc.getOrDefault(d.getId(), List.of()).size()).sum();

            StudentRecordItem item = new StudentRecordItem();
            item.setStudentId(s.getId());
            item.setStudentNo(s.getStudentNo());
            item.setArchiveCode(s.getArchiveCode());
            item.setName(s.getName());
            item.setGender(s.getGender());
            item.setCollege(s.getCollege());
            item.setMajor(s.getMajor());
            item.setClassName(s.getClassName());
            item.setEnrollmentDate(s.getEnrollmentDate());
            item.setDuration(s.getDuration());
            item.setTotalCredits(s.getTotalCredits());
            item.setAvgScore(s.getAvgScore());
            item.setGpa(s.getGpa());
            item.setCet4Score(s.getCet4Score());
            item.setCet6Score(s.getCet6Score());
            item.setPeScore(s.getPeScore());
            item.setArchiveComplete(Integer.valueOf(1).equals(s.getArchiveComplete()));
            item.setDocCount(sDocs.size());
            item.setFileCount(totalFiles);
            if (latest != null) {
                item.setLatestDocId(latest.getId());
                item.setLatestVersionNo(latest.getVersionNo());
                item.setLatestStatus(latest.getStatus());
                item.setLatestArchivedAt(latest.getArchivedAt());
                List<ArchiveFile> lf = filesByDoc.getOrDefault(latest.getId(), List.of());
                if (!lf.isEmpty()) item.setLatestFileId(lf.get(0).getId());
            }
            items.add(item);
        }
        return items;
    }

    public Map<String, Object> getStudentOptions() {
        List<StudentProfile> all = studentMapper.selectList(new LambdaQueryWrapper<StudentProfile>()
                .orderByAsc(StudentProfile::getStudentNo));
        List<String> colleges = all.stream().map(StudentProfile::getCollege).filter(c -> !isBlank(c)).distinct().sorted().toList();
        List<String> majors = all.stream().map(StudentProfile::getMajor).filter(m -> !isBlank(m)).distinct().sorted().toList();
        List<Integer> enrollYears = all.stream()
                .map(StudentProfile::getEnrollmentDate)
                .filter(Objects::nonNull)
                .map(LocalDate::getYear)
                .distinct()
                .sorted(Comparator.reverseOrder())
                .toList();
        Map<String, List<String>> classesByCollege = all.stream()
                .filter(s -> !isBlank(s.getCollege()) && !isBlank(s.getClassName()))
                .collect(Collectors.groupingBy(StudentProfile::getCollege,
                        Collectors.mapping(StudentProfile::getClassName,
                                Collectors.collectingAndThen(Collectors.toCollection(TreeSet::new), ArrayList::new))));
        List<String> allClasses = all.stream().map(StudentProfile::getClassName).filter(c -> !isBlank(c)).distinct().sorted().toList();
        List<Map<String, Object>> students = all.stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("studentNo", s.getStudentNo());
            m.put("name", s.getName());
            m.put("college", s.getCollege());
            m.put("major", s.getMajor());
            m.put("className", s.getClassName());
            return m;
        }).toList();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("colleges", colleges);
        resp.put("majors", majors);
        resp.put("enrollYears", enrollYears);
        resp.put("classes", allClasses);
        resp.put("classesByCollege", classesByCollege);
        resp.put("students", students);
        return resp;
    }

    @Transactional
    public void updateStudent(Long studentId, UpdateStudentRequest req, AuthUser operator) {
        StudentProfile s = studentMapper.selectById(studentId);
        if (s == null) throw new BizException(404, "学生不存在");
        s.setName(req.getName().trim());
        s.setGender(trimOrNull(req.getGender()));
        s.setCollege(trimOrNull(req.getCollege()));
        s.setMajor(trimOrNull(req.getMajor()));
        s.setClassName(trimOrNull(req.getClassName()));
        s.setEnrollmentDate(req.getEnrollmentDate());
        s.setDuration(trimOrNull(req.getDuration()));
        s.setTotalCredits(req.getTotalCredits());
        s.setAvgScore(req.getAvgScore());
        s.setGpa(req.getGpa());
        s.setCet4Score(req.getCet4Score());
        s.setCet6Score(req.getCet6Score());
        s.setPeScore(req.getPeScore());
        s.setArchiveComplete(isComplete(s) ? 1 : 0);
        s.setUpdatedAt(LocalDateTime.now());
        studentMapper.updateById(s);

        if (s.getUserId() != null) {
            SysUser u = userMapper.selectById(s.getUserId());
            if (u != null) {
                u.setRealName(s.getName());
                userMapper.updateById(u);
            }
        }
        auditLogService.record(operator, "UPDATE_STUDENT", "STUDENT", s.getStudentNo(),
                "更新学生档案信息：" + s.getName(), "SUCCESS");
    }

    @Transactional
    public void deleteStudent(Long studentId, AuthUser operator) {
        StudentProfile s = studentMapper.selectById(studentId);
        if (s == null) throw new BizException(404, "学生不存在");
        List<ArchiveDocument> docs = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .eq(ArchiveDocument::getStudentId, studentId));
        List<String> paths = new ArrayList<>();
        if (!docs.isEmpty()) {
            List<Long> docIds = docs.stream().map(ArchiveDocument::getId).toList();
            paths.addAll(fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                    .in(ArchiveFile::getDocumentId, docIds)).stream().map(ArchiveFile::getStoragePath).toList());
        }
        Long userId = s.getUserId();
        String sno = s.getStudentNo();
        String sname = s.getName();
        studentMapper.deleteById(studentId);
        if (userId != null) {
            SysUser u = userMapper.selectById(userId);
            if (u != null && "STUDENT".equals(u.getRole())) {
                userMapper.deleteById(userId);
            }
        }
        paths.forEach(storageService::deleteQuietly);
        auditLogService.record(operator, "DELETE_STUDENT", "STUDENT", sno,
                "删除学生档案及级联 " + docs.size() + " 份文档：" + sname, "SUCCESS");
    }

    @Transactional
    public void resetStudentPassword(Long studentId, AuthUser operator) {
        StudentProfile student = studentMapper.selectById(studentId);
        if (student == null) throw new BizException(404, "学生不存在");
        SysUser user = student.getUserId() == null ? null : userMapper.selectById(student.getUserId());
        if (user == null) {
            ensureStudentUser(student);
            studentMapper.updateById(student);
            user = userMapper.selectById(student.getUserId());
        }
        if (user == null || !"STUDENT".equals(user.getRole())) {
            throw new BizException(400, "仅支持重置学生账号密码");
        }
        user.setPasswordHash(passwordEncoder.encode(student.getStudentNo()));
        user.setMustChangePwd(1);
        int oldTv = user.getTokenVersion() == null ? 1 : user.getTokenVersion();
        user.setTokenVersion(oldTv + 1);
        userMapper.updateById(user);
        auditLogService.record(operator, "RESET_PWD", "STUDENT", student.getStudentNo(),
                "管理员重置学生密码为学号：" + student.getName() + "（已失效旧登录态）", "SUCCESS");
    }

    // ====================== 文档详情、校对、删除与个人文档 ======================

    public Map<String, Object> pageUserDocuments(AuthUser currentUser, int pageNum, int pageSize, String keyword) {
        LambdaQueryWrapper<ArchiveDocument> qw = new LambdaQueryWrapper<ArchiveDocument>()
                .orderByDesc(ArchiveDocument::getCreatedAt, ArchiveDocument::getId);

        if (currentUser.isAdmin()) {
            qw.eq(ArchiveDocument::getUploadedBy, currentUser.id());
        } else {
            StudentProfile s = studentMapper.selectOne(new LambdaQueryWrapper<StudentProfile>()
                    .eq(StudentProfile::getUserId, currentUser.id()));
            if (s == null) {
                return Map.of("records", List.of(), "total", 0L, "pageNum", pageNum, "pageSize", pageSize);
            }
            qw.eq(ArchiveDocument::getStudentId, s.getId()).eq(ArchiveDocument::getStatus, "ARCHIVED");
        }
        if (!isBlank(keyword)) {
            String kw = keyword.trim();
            qw.and(w -> w.like(ArchiveDocument::getTitle, kw).or().like(ArchiveDocument::getArchiveCode, kw));
        }

        Page<ArchiveDocument> page = docMapper.selectPage(new Page<>(Math.max(1, pageNum), Math.min(100, Math.max(1, pageSize))), qw);
        List<ArchiveDocument> docs = page.getRecords();
        Map<Long, ArchiveFile> firstFileMap = docs.isEmpty() ? Map.of()
                : fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                        .in(ArchiveFile::getDocumentId, docs.stream().map(ArchiveDocument::getId).toList())
                        .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId))
                .stream().collect(Collectors.toMap(ArchiveFile::getDocumentId, f -> f, (a, b) -> a));

        List<UserDocItem> records = docs.stream().map(d -> {
            UserDocItem item = new UserDocItem();
            item.setDocId(d.getId());
            item.setArchiveCode(d.getArchiveCode());
            item.setDocType(d.getDocType());
            item.setTitle(d.getTitle());
            item.setVersionNo(d.getVersionNo());
            item.setIsLatest(Integer.valueOf(1).equals(d.getIsLatest()));
            item.setStatus(d.getStatus());
            item.setUploadedAt(d.getArchivedAt() != null ? d.getArchivedAt() : d.getCreatedAt());
            ArchiveFile f = firstFileMap.get(d.getId());
            if (f != null) {
                item.setFirstFileId(f.getId());
                item.setFirstFileName(f.getDisplayName());
                item.setFirstFileExt(f.getExt());
            }
            return item;
        }).toList();

        return Map.of("records", records, "total", page.getTotal(), "pageNum", page.getCurrent(), "pageSize", page.getSize());
    }

    public DocumentDetailView getDocumentDetail(Long docId, AuthUser currentUser) {
        return getDocumentDetailInternal(docId, currentUser, true);
    }

    private DocumentDetailView getDocumentDetailInternal(Long docId, AuthUser currentUser, boolean logView) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案不存在");
        StudentProfile student = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        assertCanAccess(currentUser, student);

        if (logView) {
            auditLogService.record(currentUser, "VIEW_DETAIL", "DOCUMENT", String.valueOf(docId),
                    "查看档案详情：" + defaultStr(doc.getArchiveCode(), "待归档") + " " + doc.getTitle(), "SUCCESS");
        }

        List<ArchiveFile> files = fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                .eq(ArchiveFile::getDocumentId, docId)
                .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId));

        List<VersionItemView> versions = List.of();
        if (student != null) {
            versions = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                            .eq(ArchiveDocument::getStudentId, student.getId())
                            .eq(ArchiveDocument::getStatus, "ARCHIVED")
                            .orderByAsc(ArchiveDocument::getDocType)
                            .orderByDesc(ArchiveDocument::getVersionNo, ArchiveDocument::getId))
                    .stream().map(v -> {
                        VersionItemView vv = new VersionItemView();
                        vv.setDocId(v.getId());
                        vv.setDocType(v.getDocType());
                        vv.setTitle(v.getTitle());
                        vv.setVersionNo(v.getVersionNo());
                        vv.setIsLatest(Integer.valueOf(1).equals(v.getIsLatest()));
                        vv.setStatus(v.getStatus());
                        vv.setCreatedAt(v.getArchivedAt() != null ? v.getArchivedAt() : v.getCreatedAt());
                        return vv;
                    }).toList();
        }

        DocumentDetailView view = new DocumentDetailView();
        view.setDocId(doc.getId());
        view.setArchiveCode(doc.getArchiveCode());
        view.setDocType(doc.getDocType());
        view.setTitle(doc.getTitle());
        view.setVersionNo(doc.getVersionNo());
        view.setIsLatest(Integer.valueOf(1).equals(doc.getIsLatest()));
        view.setStatus(doc.getStatus());
        view.setSourceMode(doc.getSourceMode());
        view.setOcrConfidence(doc.getOcrConfidence());
        view.setOcrRawJson(doc.getOcrRawJson());
        view.setRemark(doc.getRemark());
        view.setArchivedAt(doc.getArchivedAt());
        view.setCreatedAt(doc.getCreatedAt());
        if (student != null) {
            StudentBrief b = new StudentBrief();
            b.setId(student.getId());
            b.setStudentNo(student.getStudentNo());
            b.setArchiveCode(student.getArchiveCode());
            b.setName(student.getName());
            b.setGender(student.getGender());
            b.setCollege(student.getCollege());
            b.setMajor(student.getMajor());
            b.setClassName(student.getClassName());
            b.setEnrollmentDate(student.getEnrollmentDate());
            b.setDuration(student.getDuration());
            b.setTotalCredits(student.getTotalCredits());
            b.setAvgScore(student.getAvgScore());
            b.setGpa(student.getGpa());
            b.setCet4Score(student.getCet4Score());
            b.setCet6Score(student.getCet6Score());
            b.setPeScore(student.getPeScore());
            b.setArchiveComplete(Integer.valueOf(1).equals(student.getArchiveComplete()));
            view.setStudent(b);
        }
        view.setFiles(files.stream().map(f -> {
            FileItemView fv = new FileItemView();
            fv.setId(f.getId());
            fv.setOriginalName(f.getOriginalName());
            fv.setDisplayName(f.getDisplayName());
            fv.setMimeType(f.getMimeType());
            fv.setExt(f.getExt());
            fv.setFileSize(f.getFileSize());
            fv.setSha256(f.getSha256());
            return fv;
        }).toList());
        view.setVersions(versions);
        return view;
    }

    @Transactional
    public DocumentDetailView proofreadDocument(Long docId, ProofreadRequest req, AuthUser operator) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案不存在");

        OcrResultDto.ParsedFields p = new OcrResultDto.ParsedFields();
        p.setStudentNo(req.getStudentNo().trim());
        p.setName(req.getName().trim());
        p.setGender(trimOrNull(req.getGender()));
        p.setCollege(trimOrNull(req.getCollege()));
        p.setMajor(trimOrNull(req.getMajor()));
        p.setClassName(trimOrNull(req.getClassName()));
        p.setEnrollmentDate(req.getEnrollmentDate() == null ? null : req.getEnrollmentDate().toString());
        p.setDuration(trimOrNull(req.getDuration()));
        p.setTotalCredits(req.getTotalCredits());
        p.setAvgScore(req.getAvgScore());
        p.setGpa(req.getGpa());
        p.setCet4Score(req.getCet4Score());
        p.setCet6Score(req.getCet6Score());
        p.setPeScore(req.getPeScore());

        StudentProfile student = upsertStudentFromOcr(p);
        if (!isBlank(req.getDocType())) doc.setDocType(normalizeDocType(req.getDocType()));
        if (!isBlank(req.getTitle())) doc.setTitle(req.getTitle().trim());

        Long oldStudentId = doc.getStudentId();
        ArchiveFile firstFile = getFirstFile(docId);
        if (!Objects.equals(oldStudentId, student.getId()) || !"ARCHIVED".equals(doc.getStatus())) {
            archiveToStudent(doc, firstFile, student, "人工校对并归档");
        } else {
            doc.setRemark("人工校对已保存（" + operator.username() + "）");
            docMapper.updateById(doc);
            studentMapper.update(null, new LambdaUpdateWrapper<StudentProfile>()
                    .eq(StudentProfile::getId, student.getId())
                    .set(StudentProfile::getUpdatedAt, LocalDateTime.now()));
        }
        auditLogService.record(operator, "PROOFREAD", "DOCUMENT", String.valueOf(docId),
                "保存人工校对：" + student.getStudentNo() + " " + student.getName(), "SUCCESS");
        return getDocumentDetailInternal(docId, operator, false);
    }

    @Transactional
    public void deleteDocument(Long docId, AuthUser operator) {
        ArchiveDocument doc = docMapper.selectById(docId);
        if (doc == null) throw new BizException(404, "档案不存在");
        List<ArchiveFile> files = fileMapper.selectList(new LambdaQueryWrapper<ArchiveFile>()
                .eq(ArchiveFile::getDocumentId, docId));
        List<String> paths = files.stream().map(ArchiveFile::getStoragePath).toList();

        Long studentId = doc.getStudentId();
        String docType = doc.getDocType();
        String ac = doc.getArchiveCode();
        boolean wasLatest = Integer.valueOf(1).equals(doc.getIsLatest());

        docMapper.deleteById(docId);
        paths.forEach(storageService::deleteQuietly);
        promoteNextLatestIfNeeded(studentId, docType, wasLatest);

        auditLogService.record(operator, "DELETE_DOC", "DOCUMENT", String.valueOf(docId),
                "删除文档：" + defaultStr(ac, "待归档") + " " + doc.getTitle(), "SUCCESS");
    }

    private void promoteNextLatestIfNeeded(Long studentId, String docType, boolean wasLatest) {
        if (!wasLatest || studentId == null) return;
        ArchiveDocument next = docMapper.selectOne(new LambdaQueryWrapper<ArchiveDocument>()
                .eq(ArchiveDocument::getStudentId, studentId)
                .eq(ArchiveDocument::getDocType, docType)
                .eq(ArchiveDocument::getStatus, "ARCHIVED")
                .orderByDesc(ArchiveDocument::getVersionNo, ArchiveDocument::getId)
                .last("LIMIT 1"));
        if (next != null) {
            next.setIsLatest(1);
            docMapper.updateById(next);
        }
    }

    // ====================== SHA-256 防篡改完整性核验 ======================

    public FileVerifyResult verifyFileIntegrity(Long fileId, AuthUser currentUser) {
        ArchiveFile file = fileMapper.selectById(fileId);
        if (file == null) throw new BizException(404, "文件不存在");
        ArchiveDocument doc = docMapper.selectById(file.getDocumentId());
        if (doc == null) throw new BizException(404, "所属档案不存在");
        StudentProfile student = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        assertCanAccess(currentUser, student);

        byte[] bytes = storageService.readBytes(file.getStoragePath());
        String actual = FileStorageService.sha256Hex(bytes);
        String stored = file.getSha256();
        boolean matched = stored != null && stored.equalsIgnoreCase(actual);

        FileVerifyResult res = new FileVerifyResult();
        res.setFileId(file.getId());
        res.setDisplayName(file.getDisplayName());
        res.setVerified(matched);
        res.setStoredSha256(stored);
        res.setActualSha256(actual);
        res.setCheckedAt(LocalDateTime.now());
        res.setMessage(matched ? "核验通过：磁盘文件 SHA-256 与入库记录完全一致，未被篡改" : "核验异常：磁盘文件哈希与入库记录不一致！");

        auditLogService.record(currentUser, "VERIFY_HASH", "FILE", String.valueOf(fileId),
                file.getDisplayName() + " -> " + (matched ? "一致" : "不一致"), matched ? "SUCCESS" : "FAIL");
        return res;
    }

    // ====================== 文件预览与下载（带权限校验） ======================

    public record FileBinary(byte[] bytes, String mimeType, String filename) {}

    public FileBinary loadFileForUser(Long fileId, AuthUser currentUser, boolean forDownload) {
        ArchiveFile file = fileMapper.selectById(fileId);
        if (file == null) throw new BizException(404, "文件不存在");
        ArchiveDocument doc = docMapper.selectById(file.getDocumentId());
        if (doc == null) throw new BizException(404, "所属档案不存在");
        StudentProfile student = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        assertCanAccess(currentUser, student);

        byte[] bytes = storageService.readBytes(file.getStoragePath());
        if (forDownload && properties.getWatermark().isOnDownload() && file.getMimeType().startsWith("image/")) {
            try {
                String wmText = currentUser.username() + " " + defaultStr(currentUser.realName(), "") + " " + LocalDateTime.now().format(WATERMARK_FMT);
                bytes = WatermarkUtil.applyImageWatermark(bytes, file.getExt(), wmText.trim());
            } catch (IOException e) {
                log.warn("Failed to apply download watermark: {}", e.getMessage());
            }
        }
        if (forDownload) {
            auditLogService.record(currentUser, "DOWNLOAD", "FILE", String.valueOf(fileId),
                    "下载原件：" + file.getDisplayName(), "SUCCESS");
        }
        return new FileBinary(bytes, file.getMimeType(), file.getDisplayName());
    }

    // ====================== 真实 DB 统计看板（含学院/专业双维度） ======================

    public DashboardStats getDashboardStats() {
        List<StudentProfile> students = studentMapper.selectList(null);
        List<ArchiveDocument> docs = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .orderByDesc(ArchiveDocument::getArchivedAt, ArchiveDocument::getCreatedAt));

        long totalStudents = students.size();
        long completeStudents = students.stream().filter(s -> Integer.valueOf(1).equals(s.getArchiveComplete())).count();
        long collegeCount = students.stream().map(StudentProfile::getCollege).filter(c -> !isBlank(c)).distinct().count();
        long majorCount = students.stream().map(StudentProfile::getMajor).filter(m -> !isBlank(m)).distinct().count();

        List<NameCount> collegeDist = groupAndSort(students, s -> isBlank(s.getCollege()) ? "未识别学院" : s.getCollege());
        List<NameCount> majorDist = groupAndSort(students, s -> isBlank(s.getMajor()) ? "未识别专业" : s.getMajor());

        Map<Long, StudentProfile> sMap = students.stream().collect(Collectors.toMap(StudentProfile::getId, s -> s));
        List<RecentRecord> recents = docs.stream().limit(8).map(d -> {
            RecentRecord r = new RecentRecord();
            r.setDocId(d.getId());
            r.setStatus(d.getStatus());
            r.setDocType(d.getDocType());
            r.setTime(d.getArchivedAt() != null ? d.getArchivedAt() : d.getCreatedAt());
            StudentProfile s = sMap.get(d.getStudentId());
            if (s != null) {
                r.setStudentName(s.getName());
                r.setStudentNo(s.getStudentNo());
                r.setCollege(s.getCollege());
                r.setClassName(s.getClassName());
            } else {
                r.setStudentName("待归档文件");
                r.setStudentNo("-");
                r.setCollege("-");
                r.setClassName("-");
            }
            return r;
        }).toList();

        DashboardStats stats = new DashboardStats();
        stats.setTotalStudents(totalStudents);
        stats.setCollegeCount(collegeCount);
        stats.setMajorCount(majorCount);
        stats.setCompleteStudents(completeStudents);
        stats.setCompleteRate(totalStudents == 0 ? 0.0 : Math.round(completeStudents * 1000.0 / totalStudents) / 10.0);
        stats.setPendingCount(docs.stream().filter(d -> "PENDING".equals(d.getStatus()) || "RECOGNIZING".equals(d.getStatus())).count());
        stats.setUnrecognizedCount(docs.stream().filter(d -> "UNRECOGNIZED".equals(d.getStatus())).count());
        stats.setFailedCount(docs.stream().filter(d -> "FAILED".equals(d.getStatus())).count());
        stats.setArchivedDocCount(docs.stream().filter(d -> "ARCHIVED".equals(d.getStatus())).count());
        stats.setCollegeDistribution(collegeDist);
        stats.setMajorDistribution(majorDist);
        stats.setRecentRecords(recents);
        return stats;
    }

    private List<NameCount> groupAndSort(List<StudentProfile> students, java.util.function.Function<StudentProfile, String> keyFn) {
        return students.stream()
                .collect(Collectors.groupingBy(keyFn, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(e -> {
                    NameCount nc = new NameCount();
                    nc.setName(e.getKey());
                    nc.setCount(e.getValue());
                    return nc;
                }).toList();
    }

    // ====================== 辅助方法 ======================

    private void assertCanAccess(AuthUser user, StudentProfile student) {
        if (user.isAdmin()) return;
        if (student == null || !Objects.equals(student.getUserId(), user.id())) {
            throw new BizException(403, "无权访问该档案");
        }
    }

    private ArchiveFile getFirstFile(Long docId) {
        return fileMapper.selectOne(new LambdaQueryWrapper<ArchiveFile>()
                .eq(ArchiveFile::getDocumentId, docId)
                .orderByAsc(ArchiveFile::getSortOrder, ArchiveFile::getId)
                .last("LIMIT 1"));
    }

    private UploadItemView toUploadItemView(ArchiveDocument doc, ArchiveFile file, StudentProfile student) {
        UploadItemView v = new UploadItemView();
        v.setDocId(doc.getId());
        v.setFileId(file == null ? null : file.getId());
        v.setOriginalName(file == null ? "" : file.getOriginalName());
        v.setStatus(doc.getStatus());
        v.setSourceMode(doc.getSourceMode());
        v.setDocType(doc.getDocType());
        v.setOcrConfidence(doc.getOcrConfidence());
        v.setVersionNo(doc.getVersionNo());
        v.setRemark(doc.getRemark());
        v.setCreatedAt(doc.getCreatedAt());
        if (student != null) {
            v.setStudentId(student.getId());
            v.setStudentNo(student.getStudentNo());
            v.setStudentName(student.getName());
            v.setArchiveCode(student.getArchiveCode());
        }
        return v;
    }

    private void applyParsedFields(StudentProfile s, OcrResultDto.ParsedFields p) {
        if (!isBlank(p.getName())) s.setName(p.getName().trim());
        if (!isBlank(p.getGender())) s.setGender(p.getGender().trim());
        if (!isBlank(p.getCollege())) s.setCollege(p.getCollege().trim());
        if (!isBlank(p.getMajor())) s.setMajor(p.getMajor().trim());
        if (!isBlank(p.getClassName())) s.setClassName(p.getClassName().trim());
        if (!isBlank(p.getEnrollmentDate())) {
            try {
                s.setEnrollmentDate(LocalDate.parse(p.getEnrollmentDate().trim()));
            } catch (Exception ignored) {
            }
        }
        if (!isBlank(p.getDuration())) s.setDuration(p.getDuration().trim());
        if (p.getTotalCredits() != null) s.setTotalCredits(p.getTotalCredits());
        if (p.getAvgScore() != null) s.setAvgScore(p.getAvgScore());
        if (p.getGpa() != null) s.setGpa(p.getGpa());
        if (p.getCet4Score() != null) s.setCet4Score(p.getCet4Score());
        if (p.getCet6Score() != null) s.setCet6Score(p.getCet6Score());
        if (p.getPeScore() != null) s.setPeScore(p.getPeScore());
    }

    private static boolean isComplete(StudentProfile s) {
        return !isBlank(s.getStudentNo())
                && !isBlank(s.getName())
                && !isBlank(s.getCollege())
                && !isBlank(s.getMajor())
                && !isBlank(s.getClassName());
    }

    private static String normalizeDocType(String type) {
        if (isBlank(type)) return "TRANSCRIPT";
        String t = type.trim().toUpperCase();
        return VALID_DOC_TYPES.contains(t) ? t : "OTHER";
    }

    private static String defaultTitle(String docType) {
        return switch (docType) {
            case "TRANSCRIPT" -> "学生成绩单（存档）";
            case "SUPPLEMENT" -> "补充证明材料";
            default -> "其他档案文档";
        };
    }

    private static String sanitizeFileName(String s) {
        return s.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String trimOrNull(String s) {
        return isBlank(s) ? null : s.trim();
    }

    private static String defaultStr(String s, String fallback) {
        return isBlank(s) ? fallback : s.trim();
    }
}
