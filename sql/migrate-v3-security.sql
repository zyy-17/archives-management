USE `archives_management`;

-- 幂等添加 sys_user.token_version 列（兼容 MySQL 8.0）
SET @col_exists := (
  SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = 'archives_management'
    AND table_name = 'sys_user'
    AND column_name = 'token_version'
);
SET @ddl := IF(
  @col_exists = 0,
  'ALTER TABLE sys_user ADD COLUMN token_version INT NOT NULL DEFAULT 1 COMMENT ''令牌版本'' AFTER must_change_pwd',
  'SELECT ''token_version already exists'' AS info'
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
