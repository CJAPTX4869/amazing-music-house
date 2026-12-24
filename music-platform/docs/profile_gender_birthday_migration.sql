-- 2026-12-22：个人资料支持性别 / 生日（3307 music_db）
-- gender: 0=保密 1=男 2=女；birthday: 可空日期
ALTER TABLE sys_user
  ADD COLUMN gender TINYINT NOT NULL DEFAULT 0 COMMENT '0=保密 1=男 2=女' AFTER region,
  ADD COLUMN birthday DATE NULL COMMENT '生日' AFTER gender;
