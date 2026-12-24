-- 2026-12-22：资料字段统一可见性（3307 music_db）
-- visibility: 0=仅自己 1=公开；没有行时后端默认 gender/region/signature 公开、birthday 仅自己
CREATE TABLE IF NOT EXISTS user_profile_visibility (
  user_id BIGINT NOT NULL,
  field_code VARCHAR(32) NOT NULL,
  visibility TINYINT NOT NULL DEFAULT 0 COMMENT '0=仅自己 1=公开',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, field_code),
  KEY idx_visibility_field (field_code, visibility)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 现有普通用户按兼容默认值初始化（生日默认不公开）
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility)
SELECT id, 'gender', 1 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility)
SELECT id, 'birthday', 0 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility)
SELECT id, 'region', 1 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility)
SELECT id, 'signature', 1 FROM sys_user WHERE role = 0;
