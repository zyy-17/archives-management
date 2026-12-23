package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("archive_file")
public class ArchiveFile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long documentId;
    private String originalName;
    private String displayName;
    private String storagePath;
    private String mimeType;
    private String ext;
    private Long fileSize;
    private String sha256;
    private Integer sortOrder;
    private LocalDateTime createdAt;
}
