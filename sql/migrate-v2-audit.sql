USE `archives_management`;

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
