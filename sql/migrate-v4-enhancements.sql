-- v4 增强迁移脚本：课程明细表 + 学生纠错申请表
USE `archives_management`;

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
