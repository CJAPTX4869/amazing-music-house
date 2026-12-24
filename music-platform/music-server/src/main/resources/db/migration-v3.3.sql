-- V3.3：幂等补齐旧库缺失的 song.tags
-- 适用：从 V3.0/V3.1 升级的库（CREATE TABLE IF NOT EXISTS 不会给已有 song 表补新列）
-- 用法：mysql -u root -p --default-character-set=utf8mb4 music_db < migration-v3.3.sql

USE music_db;

SET @tags_exists := (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'song' AND COLUMN_NAME = 'tags'
);
SET @add_tags_sql := IF(@tags_exists = 0,
  'ALTER TABLE song ADD COLUMN tags VARCHAR(150) DEFAULT NULL COMMENT ''标签（逗号分隔，最多3个）''',
  'SELECT ''song.tags already exists'' AS migration_info');
PREPARE add_tags_stmt FROM @add_tags_sql;
EXECUTE add_tags_stmt;
DEALLOCATE PREPARE add_tags_stmt;
