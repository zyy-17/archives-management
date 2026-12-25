package com.archives.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class ArchiveDtos {

    @Data
    public static class StudentRecordItem {
        private Long studentId;
        private String studentNo;
        private String archiveCode;
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private LocalDate enrollmentDate;
        private String duration;
        private BigDecimal totalCredits;
        private BigDecimal avgScore;
        private BigDecimal gpa;
        private Integer cet4Score;
        private Integer cet6Score;
        private BigDecimal peScore;
        private Boolean archiveComplete;
        private Integer docCount;
        private Integer fileCount;
        private Long latestDocId;
        private Long latestFileId;
        private Integer latestVersionNo;
        private String latestStatus;
        private LocalDateTime latestArchivedAt;
    }

    @Data
    public static class UpdateStudentRequest {
        @NotBlank(message = "姓名不能为空")
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private LocalDate enrollmentDate;
        private String duration;
        private BigDecimal totalCredits;
        private BigDecimal avgScore;
        private BigDecimal gpa;
        private Integer cet4Score;
        private Integer cet6Score;
        private BigDecimal peScore;
    }

    @Data
    public static class AssignUploadRequest {
        /** 可选：已有学生 ID */
        private Long studentId;
        /** 若不选已有学生，可填写新学号与姓名自动建档 */
        private String studentNo;
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private LocalDate enrollmentDate;
        private String duration;
        private String docType;
        private String title;
    }

    @Data
    public static class ProofreadRequest {
        private String title;
        private String docType;
        @NotBlank(message = "学号不能为空")
        private String studentNo;
        @NotBlank(message = "姓名不能为空")
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private LocalDate enrollmentDate;
        private String duration;
        private BigDecimal totalCredits;
        private BigDecimal avgScore;
        private BigDecimal gpa;
        private Integer cet4Score;
        private Integer cet6Score;
        private BigDecimal peScore;
    }

    @Data
    public static class UploadItemView {
        private Long docId;
        private Long fileId;
        private String originalName;
        private String status;
        private String sourceMode;
        private String docType;
        private BigDecimal ocrConfidence;
        private Long studentId;
        private String studentNo;
        private String studentName;
        private String archiveCode;
        private Integer versionNo;
        private String remark;
        private LocalDateTime createdAt;
    }

    @Data
    public static class DocumentDetailView {
        private Long docId;
        private String archiveCode;
        private String docType;
        private String title;
        private Integer versionNo;
        private Boolean isLatest;
        private String status;
        private String sourceMode;
        private BigDecimal ocrConfidence;
        private String ocrRawJson;
        private String remark;
        private LocalDateTime archivedAt;
        private LocalDateTime createdAt;
        private StudentBrief student;
        private List<FileItemView> files;
        private List<VersionItemView> versions;
    }

    @Data
    public static class StudentBrief {
        private Long id;
        private String studentNo;
        private String archiveCode;
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private LocalDate enrollmentDate;
        private String duration;
        private BigDecimal totalCredits;
        private BigDecimal avgScore;
        private BigDecimal gpa;
        private Integer cet4Score;
        private Integer cet6Score;
        private BigDecimal peScore;
        private Boolean archiveComplete;
    }

    @Data
    public static class FileItemView {
        private Long id;
        private String originalName;
        private String displayName;
        private String mimeType;
        private String ext;
        private Long fileSize;
        private String sha256;
    }

    @Data
    public static class VersionItemView {
        private Long docId;
        private String docType;
        private String title;
        private Integer versionNo;
        private Boolean isLatest;
        private String status;
        private LocalDateTime createdAt;
    }

    @Data
    public static class UserDocItem {
        private Long docId;
        private String archiveCode;
        private String docType;
        private String title;
        private Integer versionNo;
        private Boolean isLatest;
        private String status;
        private Long firstFileId;
        private String firstFileName;
        private String firstFileExt;
        private LocalDateTime uploadedAt;
    }

    @Data
    public static class DashboardStats {
        private long totalStudents;
        private long collegeCount;
        private long majorCount;
        private long completeStudents;
        private double completeRate;
        private long pendingCount;
        private long unrecognizedCount;
        private long failedCount;
        private long archivedDocCount;
        private List<NameCount> collegeDistribution;
        private List<NameCount> majorDistribution;
        private List<RecentRecord> recentRecords;
    }

    @Data
    public static class FileVerifyResult {
        private Long fileId;
        private String displayName;
        private Boolean verified;
        private String storedSha256;
        private String actualSha256;
        private String message;
        private LocalDateTime checkedAt;
    }

    @Data
    public static class NameCount {
        private String name;
        private long count;
    }

    @Data
    public static class RecentRecord {
        private Long docId;
        private String studentName;
        private String studentNo;
        private String college;
        private String className;
        private String status;
        private String docType;
        private LocalDateTime time;
    }
}
