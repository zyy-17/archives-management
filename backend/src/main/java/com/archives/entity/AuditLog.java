package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("audit_log")
public class AuditLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String username;
    private String realName;
    private String role;
    private String action;
    private String targetType;
    private String targetId;
    private String detail;
    private String ipAddr;
    @TableField(exist = false)
    private String ipRegion;
    private String result;
    private LocalDateTime createdAt;
}
