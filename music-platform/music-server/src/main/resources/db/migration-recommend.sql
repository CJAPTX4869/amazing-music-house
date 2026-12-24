-- 推荐系统最小闭环：5 张表
-- 适用 MySQL 8.0/8.4；本脚本幂等，只创建缺失表，不修改已有业务表。
-- 用法：mysql --default-character-set=utf8mb4 -u root -p music_db < migration-recommend.sql

USE music_db;

CREATE TABLE IF NOT EXISTS song_tag (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  song_id BIGINT NOT NULL COMMENT '歌曲 ID',
  dimension VARCHAR(32) NOT NULL COMMENT '维度：emotion/scene/style/language',
  tag VARCHAR(64) NOT NULL COMMENT '标签值，如 治愈/睡前/华语',
  weight DECIMAL(6,4) NOT NULL DEFAULT 1.0000 COMMENT '置信度 0~1',
  source VARCHAR(16) NOT NULL DEFAULT 'rule' COMMENT '来源：rule/llm/manual',
  model VARCHAR(128) DEFAULT NULL COMMENT '生成该标签的模型或版本',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_song_dim_tag (song_id, dimension, tag),
  KEY idx_dim_tag (dimension, tag),
  KEY idx_song_id (song_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲语义标签（供推荐，不替代 song.tags 展示标签）';

CREATE TABLE IF NOT EXISTS song_embedding (
  song_id BIGINT NOT NULL COMMENT '歌曲 ID，一首歌当前只保留一条最新向量',
  model VARCHAR(128) NOT NULL COMMENT '嵌入模型，如 BAAI/bge-m3',
  dim INT NOT NULL COMMENT '向量维度',
  vector JSON NOT NULL COMMENT 'L2 归一化后的浮点数组',
  content_hash VARCHAR(64) NOT NULL COMMENT '生成向量所用文本的 SHA-256',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (song_id),
  KEY idx_model (model)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲 BGE 向量（内容 hash 变才重算）';

CREATE TABLE IF NOT EXISTS user_tag (
  user_id BIGINT NOT NULL COMMENT '用户 ID',
  dimension VARCHAR(32) NOT NULL COMMENT '标签维度，与 song_tag.dimension 同空间',
  tag VARCHAR(64) NOT NULL COMMENT '兴趣标签',
  weight DOUBLE NOT NULL DEFAULT 0 COMMENT '兴趣权重，可正可负',
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (user_id, dimension, tag),
  KEY idx_dim_tag_weight (dimension, tag, weight)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户兴趣画像（由 behavior_log 汇总）';

CREATE TABLE IF NOT EXISTS behavior_log (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  event_id VARCHAR(64) NOT NULL COMMENT '客户端幂等键（建议 UUID），重复上报不重复入库',
  user_id BIGINT NOT NULL COMMENT '用户 ID',
  song_id BIGINT NOT NULL COMMENT '歌曲 ID',
  session_id VARCHAR(64) DEFAULT NULL COMMENT '一次播放会话 ID',
  scene VARCHAR(32) DEFAULT NULL COMMENT '来源推荐场景：SIMILAR/GUESS/GUESS_TEMP/DAILY',
  action VARCHAR(24) NOT NULL COMMENT 'play/progress/complete/skip/favorite/unfavorite/download',
  play_seconds DOUBLE NOT NULL DEFAULT 0 COMMENT '本次实际播放秒数',
  total_seconds DOUBLE NOT NULL DEFAULT 0 COMMENT '歌曲总时长（秒）',
  played_ratio DOUBLE NOT NULL DEFAULT 0 COMMENT 'play_seconds / total_seconds，服务端计算并截断到 0~1',
  anchor_song_id BIGINT DEFAULT NULL COMMENT '推荐锚点歌曲（相似/临时歌单）',
  request_id VARCHAR(64) DEFAULT NULL COMMENT '对应一次推荐请求的 request_id，便于效果归因',
  client_time DATETIME(3) DEFAULT NULL COMMENT '客户端事件时间',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '服务端接收时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_event_id (event_id),
  KEY idx_user_time (user_id, created_at),
  KEY idx_song_time (song_id, created_at),
  KEY idx_action_time (action, created_at),
  KEY idx_session (session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户行为日志（推荐闭环的原始反馈）';

CREATE TABLE IF NOT EXISTS recommend_cache (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id BIGINT NOT NULL COMMENT '用户 ID；公共候选缓存可用 0',
  scene VARCHAR(32) NOT NULL COMMENT 'SIMILAR/GUESS/GUESS_TEMP/DAILY',
  context_hash VARCHAR(64) NOT NULL COMMENT '用户/锚点/日期/刷新种子/消融参数的哈希',
  anchor_song_id BIGINT DEFAULT NULL COMMENT '锚点歌曲',
  song_ids JSON NOT NULL COMMENT '按最终顺序保存的歌曲 ID 数组',
  scores JSON DEFAULT NULL COMMENT '与 song_ids 同序的分数数组',
  decision_path JSON DEFAULT NULL COMMENT 'LangGraph 决策路径（解释/调试用）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  expires_at DATETIME NOT NULL COMMENT '过期时间；过期后重新召回决策',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rec_context (user_id, scene, context_hash),
  KEY idx_expires (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推荐结果缓存（含决策路径）';
