-- 旧 user_tag 只有 (user_id, tag)，不同维度的同名标签（如“其他”）会冲突。
-- 本脚本只为已有表补 dimension；新库直接用 migration-recommend.sql 的全新定义。
-- 只在 user_tag 为空或维度化前执行一次。
USE music_db;

ALTER TABLE user_tag
  ADD COLUMN dimension VARCHAR(32) NOT NULL DEFAULT '' COMMENT '标签维度，与 song_tag.dimension 同空间' AFTER user_id;

ALTER TABLE user_tag
  DROP PRIMARY KEY,
  ADD PRIMARY KEY (user_id, dimension, tag),
  DROP INDEX idx_tag_weight,
  ADD INDEX idx_dim_tag_weight (dimension, tag, weight);
