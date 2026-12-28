package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("correction_request")
public class CorrectionRequest {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long documentId;
    private Long studentId;
    private Long requesterId;
    private String requesterName;
    private String studentNo;
    private String fieldName;
    private String fieldLabel;
    private String currentValue;
    private String suggestedValue;
    private String reason;
    private String status;
    private Long reviewerId;
    private String reviewerName;
    private String reviewReply;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
