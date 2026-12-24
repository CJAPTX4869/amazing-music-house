-- 一次性：旧版生产库(12表) -> 当前 V1 基线结构
-- 适用：线上旧库只有12表、无 gender/birthday/album_id 时，由 DBA/高权限迁移账号执行一次。
-- 不删除/不修改现有业务数据；保留旧库多出的 song.tags 列。
-- 执行前备份。执行成功后新应用首次启动由 Flyway baseline V1（不会重跑 V1）。
-- 不要在已经是当前V1结构的库上重复执行（ALTER ADD COLUMN 不是幂等的）。

CREATE TABLE IF NOT EXISTS `agent_conversation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `title` varchar(120) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '新的对话',
  `scene_mode` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `state_json` longtext COLLATE utf8mb4_unicode_ci,
  `summary` text COLLATE utf8mb4_unicode_ci,
  `last_message_at` datetime DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_agent_conv_user` (`user_id`,`deleted`,`last_message_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `agent_memory` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `kind` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'preference',
  `content` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  `importance` decimal(3,2) NOT NULL DEFAULT '0.50',
  `source_message_id` bigint DEFAULT NULL,
  `superseded_by` bigint DEFAULT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_agent_mem_user` (`user_id`,`deleted`,`importance`,`updated_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `agent_message` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `conversation_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  `role` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL,
  `content` mediumtext COLLATE utf8mb4_unicode_ci,
  `items_json` longtext COLLATE utf8mb4_unicode_ci,
  `external_json` longtext COLLATE utf8mb4_unicode_ci,
  `citations_json` longtext COLLATE utf8mb4_unicode_ci,
  `quick_replies_json` text COLLATE utf8mb4_unicode_ci,
  `state_json` text COLLATE utf8mb4_unicode_ci,
  `meta_json` text COLLATE utf8mb4_unicode_ci,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_agent_msg_conv` (`conversation_id`,`id`),
  KEY `idx_agent_msg_user` (`user_id`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `agent_persona` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_id` bigint NOT NULL,
  `name` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '小奇',
  `avatar_path` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `personality` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `speaking_style` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `background` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `example_phrases` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voice_provider` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voice_id` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `voice_speed` decimal(4,2) DEFAULT NULL,
  `voice_pitch` decimal(4,2) DEFAULT NULL,
  `is_active` tinyint NOT NULL DEFAULT '0',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_agent_persona_user` (`user_id`,`deleted`,`is_active`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `album` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `normalized_name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `primary_artist_id` bigint DEFAULT NULL,
  `cover_path` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `release_year` int DEFAULT NULL,
  `description` text COLLATE utf8mb4_unicode_ci,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_album_name_primary_artist` (`normalized_name`,`primary_artist_id`),
  KEY `idx_album_primary_artist` (`primary_artist_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑实体';

CREATE TABLE IF NOT EXISTS `album_artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `album_id` bigint NOT NULL,
  `artist_id` bigint NOT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'performer',
  `position` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_album_artist_role` (`album_id`,`artist_id`,`role`),
  KEY `idx_album_artist_artist` (`artist_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑-歌手多对多';

CREATE TABLE IF NOT EXISTS `artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `normalized_name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `avatar_path` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bio` text COLLATE utf8mb4_unicode_ci,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_artist_normalized_name` (`normalized_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌手实体';

CREATE TABLE IF NOT EXISTS `behavior_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `event_id` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '客户端幂等键（建议 UUID），重复上报不重复入库',
  `user_id` bigint NOT NULL COMMENT '用户 ID',
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `session_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '一次播放会话 ID',
  `scene` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源推荐场景：SIMILAR/GUESS/GUESS_TEMP/DAILY',
  `action` varchar(24) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'play/progress/complete/skip/favorite/unfavorite/download',
  `play_seconds` double NOT NULL DEFAULT '0' COMMENT '本次实际播放秒数',
  `total_seconds` double NOT NULL DEFAULT '0' COMMENT '歌曲总时长（秒）',
  `played_ratio` double NOT NULL DEFAULT '0' COMMENT 'play_seconds / total_seconds，服务端计算并截断到 0~1',
  `anchor_song_id` bigint DEFAULT NULL COMMENT '推荐锚点歌曲（相似/临时歌单）',
  `request_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '对应一次推荐请求的 request_id，便于效果归因',
  `client_time` datetime(3) DEFAULT NULL COMMENT '客户端事件时间',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '服务端接收时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_event_id` (`event_id`),
  KEY `idx_user_time` (`user_id`,`created_at`),
  KEY `idx_song_time` (`song_id`,`created_at`),
  KEY `idx_action_time` (`action`,`created_at`),
  KEY `idx_session` (`session_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户行为日志（推荐闭环的原始反馈）';

CREATE TABLE IF NOT EXISTS `recommend_cache` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户 ID；公共候选缓存可用 0',
  `scene` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SIMILAR/GUESS/GUESS_TEMP/DAILY',
  `context_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户/锚点/日期/刷新种子/消融参数的哈希',
  `anchor_song_id` bigint DEFAULT NULL COMMENT '锚点歌曲',
  `song_ids` json NOT NULL COMMENT '按最终顺序保存的歌曲 ID 数组',
  `scores` json DEFAULT NULL COMMENT '与 song_ids 同序的分数数组',
  `decision_path` json DEFAULT NULL COMMENT 'LangGraph 决策路径（解释/调试用）',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `expires_at` datetime NOT NULL COMMENT '过期时间；过期后重新召回决策',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_rec_context` (`user_id`,`scene`,`context_hash`),
  KEY `idx_expires` (`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推荐结果缓存（含决策路径）';

CREATE TABLE IF NOT EXISTS `song_artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `song_id` bigint NOT NULL,
  `artist_id` bigint NOT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'performer',
  `position` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_song_artist_role` (`song_id`,`artist_id`,`role`),
  KEY `idx_song_artist_artist` (`artist_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲-歌手多对多';

CREATE TABLE IF NOT EXISTS `song_embedding` (
  `song_id` bigint NOT NULL COMMENT '歌曲 ID，一首歌当前只保留一条最新向量',
  `model` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '嵌入模型，如 BAAI/bge-m3',
  `dim` int NOT NULL COMMENT '向量维度',
  `vector` json NOT NULL COMMENT 'L2 归一化后的浮点数组',
  `content_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '生成向量所用文本的 SHA-256',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`song_id`),
  KEY `idx_model` (`model`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲 BGE 向量（内容 hash 变才重算）';

CREATE TABLE IF NOT EXISTS `song_tag` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `dimension` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '维度：emotion/scene/style/language',
  `tag` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '标签值，如 治愈/睡前/华语',
  `weight` decimal(6,4) NOT NULL DEFAULT '1.0000' COMMENT '置信度 0~1',
  `source` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'rule' COMMENT '来源：rule/llm/manual',
  `model` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '生成该标签的模型或版本',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_song_dim_tag` (`song_id`,`dimension`,`tag`),
  KEY `idx_dim_tag` (`dimension`,`tag`),
  KEY `idx_song_id` (`song_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲语义标签（供推荐，不替代 song.tags 展示标签）';

CREATE TABLE IF NOT EXISTS `user_profile_visibility` (
  `user_id` bigint NOT NULL,
  `field_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `visibility` tinyint NOT NULL DEFAULT '0' COMMENT '0=仅自己 1=公开',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`,`field_code`),
  KEY `idx_visibility_field` (`field_code`,`visibility`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_tag` (
  `user_id` bigint NOT NULL COMMENT '用户 ID',
  `dimension` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '标签维度，与 song_tag.dimension 同空间',
  `tag` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '兴趣标签',
  `weight` double NOT NULL DEFAULT '0' COMMENT '兴趣权重，可正可负',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`,`dimension`,`tag`),
  KEY `idx_dim_tag_weight` (`dimension`,`tag`,`weight`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户兴趣画像（由 behavior_log 汇总）';

ALTER TABLE `song` ADD COLUMN `album_id` bigint DEFAULT NULL;
ALTER TABLE `sys_user` ADD COLUMN `gender` tinyint NOT NULL DEFAULT '0' COMMENT '0=保密 1=男 2=女';
ALTER TABLE `sys_user` ADD COLUMN `birthday` date DEFAULT NULL COMMENT '生日，仅月日年展示';
ALTER TABLE `song` ADD KEY `idx_song_album_id` (`album_id`);

-- 为现有普通用户初始化默认可见性（生日默认仅自己，其余公开）
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility) SELECT id, 'gender', 1 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility) SELECT id, 'birthday', 0 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility) SELECT id, 'region', 1 FROM sys_user WHERE role = 0;
INSERT IGNORE INTO user_profile_visibility(user_id, field_code, visibility) SELECT id, 'signature', 1 FROM sys_user WHERE role = 0;
