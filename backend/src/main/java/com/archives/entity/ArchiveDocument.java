package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("archive_document")
public class ArchiveDocument {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private String archiveCode;
    private String docType;
    private String title;
    private Integer versionNo;
    private Integer isLatest;
    private String status;
    private String sourceMode;
    private BigDecimal ocrConfidence;
    private String ocrRawJson;
    private String remark;
    private Long uploadedBy;
    private LocalDateTime archivedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
