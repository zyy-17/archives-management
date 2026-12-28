CREATE DATABASE IF NOT EXISTS `archives_management`
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE `archives_management`;

-- 1. 系统用户表（管理员与学生双角色）
CREATE TABLE IF NOT EXISTS `sys_user` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `username`        VARCHAR(64)  NOT NULL COMMENT '登录账号（admin 或 学号）',
    `password_hash`   VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
    `real_name`       VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '真实姓名',
    `role`            VARCHAR(20)  NOT NULL COMMENT '角色：ADMIN / STUDENT',
    `must_change_pwd` TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否需要首次改密：1是 0否',
    `token_version`   INT          NOT NULL DEFAULT 1 COMMENT '令牌版本（改密/重置时递增以踢掉旧设备）',
    `status`          TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '状态：1启用 0禁用',
    `created_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_sys_user_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表';

-- 2. 学生档案信息表（头部元数据 + 学业汇总）
CREATE TABLE IF NOT EXISTS `student_profile` (
    `id`               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`          BIGINT        DEFAULT NULL COMMENT '关联登录账号 sys_user.id',
    `student_no`       VARCHAR(32)   NOT NULL COMMENT '学号',
    `archive_code`     VARCHAR(64)   NOT NULL COMMENT '档案编号，如 ARC-20907452',
    `name`             VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '姓名',
    `gender`           VARCHAR(10)   DEFAULT NULL COMMENT '性别',
    `college`          VARCHAR(100)  DEFAULT NULL COMMENT '学院',
    `major`            VARCHAR(100)  DEFAULT NULL COMMENT '专业',
    `class_name`       VARCHAR(64)   DEFAULT NULL COMMENT '班级',
    `enrollment_date`  DATE          DEFAULT NULL COMMENT '入学日期',
    `duration`         VARCHAR(20)   DEFAULT NULL COMMENT '学制，如 4年',
    `total_credits`    DECIMAL(6,2)  DEFAULT NULL COMMENT '获得总学分',
    `avg_score`        DECIMAL(5,2)  DEFAULT NULL COMMENT '平均学分绩',
    `gpa`              DECIMAL(4,2)  DEFAULT NULL COMMENT 'GPA',
    `cet4_score`       INT           DEFAULT NULL COMMENT '大学英语四级成绩',
    `cet6_score`       INT           DEFAULT NULL COMMENT '大学英语六级成绩',
    `pe_score`         DECIMAL(5,2)  DEFAULT NULL COMMENT '体测成绩',
    `archive_complete` TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '关键元数据是否完整：1完整 0缺项',
    `created_at`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_student_no` (`student_no`),
    UNIQUE KEY `uk_archive_code` (`archive_code`),
    UNIQUE KEY `uk_student_user_id` (`user_id`),
    KEY `idx_student_college_class` (`college`, `class_name`),
    KEY `idx_student_name` (`name`),
    CONSTRAINT `fk_student_user` FOREIGN KEY (`user_id`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生档案信息表';

-- 3. 档案文档表（支持一名学生多份文件与历史版本）
CREATE TABLE IF NOT EXISTS `archive_document` (
    `id`             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `student_id`     BIGINT        DEFAULT NULL COMMENT '关联学生，未识别待指定时可空',
    `archive_code`   VARCHAR(64)   DEFAULT NULL COMMENT '档案编号冗余字段，便于检索',
    `doc_type`       VARCHAR(32)   NOT NULL DEFAULT 'TRANSCRIPT' COMMENT 'TRANSCRIPT / SUPPLEMENT / OTHER',
    `title`          VARCHAR(128)  NOT NULL DEFAULT '学生成绩单(存档)' COMMENT '文档标题',
    `version_no`     INT           NOT NULL DEFAULT 1 COMMENT '同学生同类型版本号',
    `is_latest`      TINYINT(1)    NOT NULL DEFAULT 1 COMMENT '1当前最新 0历史版本',
    `status`         VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RECOGNIZING/ARCHIVED/UNRECOGNIZED/FAILED',
    `source_mode`    VARCHAR(20)   NOT NULL DEFAULT 'AUTO_OCR' COMMENT 'AUTO_OCR / MANUAL',
    `ocr_confidence` DECIMAL(5,4)  DEFAULT NULL COMMENT 'OCR 置信度 0~1',
    `ocr_raw_json`   JSON          DEFAULT NULL COMMENT 'OCR 原始解析 JSON（含告警与原行文本）',
    `remark`         VARCHAR(500)  DEFAULT NULL COMMENT '处理说明或失败原因',
    `uploaded_by`    BIGINT        DEFAULT NULL COMMENT '上传操作人 sys_user.id',
    `archived_at`    DATETIME      DEFAULT NULL COMMENT '归档时间',
    `created_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`     DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_doc_student_type_latest` (`student_id`, `doc_type`, `is_latest`),
    KEY `idx_doc_status` (`status`),
    KEY `idx_doc_archived_at` (`archived_at`),
    CONSTRAINT `fk_doc_student` FOREIGN KEY (`student_id`) REFERENCES `student_profile` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_doc_uploader` FOREIGN KEY (`uploaded_by`) REFERENCES `sys_user` (`id`) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='档案文档表';

-- 4. 档案附件文件表（支持单份文档关联多页/多文件）
CREATE TABLE IF NOT EXISTS `archive_file` (
    `id`            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `document_id`   BIGINT        NOT NULL COMMENT '关联 archive_document.id',
    `original_name` VARCHAR(255)  NOT NULL COMMENT '原始文件名',
    `display_name`  VARCHAR(255)  NOT NULL COMMENT '展示文件名（如 学号-姓名-0001.jpg）',
    `storage_path`  VARCHAR(512)  NOT NULL COMMENT '相对于 storage/ 的安全路径',
    `mime_type`     VARCHAR(100)  NOT NULL DEFAULT 'application/octet-stream',
    `ext`           VARCHAR(20)   NOT NULL DEFAULT '',
    `file_size`     BIGINT        NOT NULL DEFAULT 0 COMMENT '字节数',
    `sha256`        CHAR(64)      DEFAULT NULL COMMENT 'SHA-256 哈希（后续查重/防篡改预留）',
    `sort_order`    INT           NOT NULL DEFAULT 0,
    `created_at`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_file_doc` (`document_id`),
    KEY `idx_file_sha256` (`sha256`),
    CONSTRAINT `fk_file_doc` FOREIGN KEY (`document_id`) REFERENCES `archive_document` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='档案附件文件表';

-- 5. 操作审计日志表
CREATE TABLE IF NOT EXISTS `audit_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT       DEFAULT NULL COMMENT '操作人 sys_user.id',
    `username`    VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '操作人账号',
    `real_name`   VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '操作人姓名',
    `role`        VARCHAR(20)  NOT NULL DEFAULT '' COMMENT '角色 ADMIN / STUDENT / ANONYMOUS',
    `action`      VARCHAR(40)  NOT NULL COMMENT '动作类型',
    `target_type` VARCHAR(40)  DEFAULT NULL COMMENT '目标类型 STUDENT / DOCUMENT / FILE / USER',
    `target_id`   VARCHAR(64)  DEFAULT NULL COMMENT '目标 ID 或学号',
    `detail`      VARCHAR(500) DEFAULT NULL COMMENT '操作摘要',
    `ip_addr`     VARCHAR(64)  DEFAULT NULL COMMENT '来源 IP',
    `result`      VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS / FAIL / BLOCKED',
    `created_at`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_audit_action` (`action`),
    KEY `idx_audit_username` (`username`),
    KEY `idx_audit_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='操作审计日志表';

-- 6. 成绩单课程明细表
CREATE TABLE IF NOT EXISTS `student_course` (
    `id`            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `document_id`   BIGINT        NOT NULL COMMENT '关联 archive_document.id',
    `student_id`    BIGINT        DEFAULT NULL COMMENT '关联 student_profile.id',
    `term`          VARCHAR(40)   NOT NULL DEFAULT '' COMMENT '学年学期',
    `course_name`   VARCHAR(128)  NOT NULL COMMENT '课程名称',
    `credit`        DECIMAL(5,2)  DEFAULT NULL COMMENT '学分',
    `course_type`   VARCHAR(20)   NOT NULL DEFAULT '' COMMENT '课程属性：必修/选修/公选/任选/限选',
    `score`         VARCHAR(20)   NOT NULL DEFAULT '' COMMENT '原始成绩（数字或五级制）',
    `makeup_score`  VARCHAR(20)   DEFAULT NULL COMMENT '补考成绩',
    `status`        VARCHAR(20)   NOT NULL DEFAULT '正常' COMMENT '状态：正常/挂科/补考通过',
    `confidence`    DECIMAL(5,4)  DEFAULT NULL COMMENT '该行识别置信度',
    `created_at`    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_course_doc` (`document_id`),
    KEY `idx_course_student` (`student_id`),
    CONSTRAINT `fk_course_doc` FOREIGN KEY (`document_id`) REFERENCES `archive_document` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_course_student` FOREIGN KEY (`student_id`) REFERENCES `student_profile` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='成绩单课程明细表';

-- 7. 学生档案纠错申请表
CREATE TABLE IF NOT EXISTS `correction_request` (
    `id`              BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
    `document_id`     BIGINT        NOT NULL COMMENT '关联 archive_document.id',
    `student_id`      BIGINT        DEFAULT NULL COMMENT '关联 student_profile.id',
    `requester_id`    BIGINT        NOT NULL COMMENT '申请人 sys_user.id',
    `requester_name`  VARCHAR(64)   NOT NULL DEFAULT '' COMMENT '申请人姓名',
    `student_no`      VARCHAR(32)   NOT NULL DEFAULT '' COMMENT '学号',
    `field_name`      VARCHAR(40)   NOT NULL COMMENT '申请修正字段名',
    `field_label`     VARCHAR(40)   NOT NULL DEFAULT '' COMMENT '字段中文名',
    `current_value`   VARCHAR(200)  DEFAULT NULL COMMENT '当前值',
    `suggested_value` VARCHAR(200)  NOT NULL COMMENT '建议修改值',
    `reason`          VARCHAR(500)  DEFAULT NULL COMMENT '申请原因',
    `status`          VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/REJECTED',
    `reviewer_id`     BIGINT        DEFAULT NULL COMMENT '审核管理员 sys_user.id',
    `reviewer_name`   VARCHAR(64)   DEFAULT NULL COMMENT '审核人姓名',
    `review_reply`    VARCHAR(500)  DEFAULT NULL COMMENT '审核回复',
    `reviewed_at`     DATETIME      DEFAULT NULL COMMENT '审核时间',
    `created_at`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at`      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_corr_status` (`status`),
    KEY `idx_corr_requester` (`requester_id`),
    KEY `idx_corr_doc` (`document_id`),
    CONSTRAINT `fk_corr_doc` FOREIGN KEY (`document_id`) REFERENCES `archive_document` (`id`) ON DELETE CASCADE,
    CONSTRAINT `fk_corr_requester` FOREIGN KEY (`requester_id`) REFERENCES `sys_user` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学生档案纠错申请表';
