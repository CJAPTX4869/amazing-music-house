/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_conversation` (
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
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_memory` (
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
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_message` (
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
) ENGINE=InnoDB AUTO_INCREMENT=61 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `agent_persona` (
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
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `album` (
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
) ENGINE=InnoDB AUTO_INCREMENT=591 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑实体';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `album_artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `album_id` bigint NOT NULL,
  `artist_id` bigint NOT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'performer',
  `position` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_album_artist_role` (`album_id`,`artist_id`,`role`),
  KEY `idx_album_artist_artist` (`artist_id`)
) ENGINE=InnoDB AUTO_INCREMENT=1131 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑-歌手多对多';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `normalized_name` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `avatar_path` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `bio` text COLLATE utf8mb4_unicode_ci,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_artist_normalized_name` (`normalized_name`)
) ENGINE=InnoDB AUTO_INCREMENT=595 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌手实体';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `behavior_log` (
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
) ENGINE=InnoDB AUTO_INCREMENT=420 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户行为日志（推荐闭环的原始反馈）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `comment_like` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `comment_id` bigint NOT NULL COMMENT '评论 ID',
  `user_id` bigint NOT NULL COMMENT '点赞用户 ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_comment_user` (`comment_id`,`user_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=37 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评论点赞表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `download_record` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `user_id` bigint DEFAULT NULL COMMENT '下载用户 ID（可为空=匿名/游客）',
  `ip` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源 IP',
  `user_agent` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '浏览器 UA',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_song` (`song_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='下载记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `emoji` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '表情名（评论占位符 [name]）',
  `path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '图片相对路径',
  `sort` int NOT NULL DEFAULT '0' COMMENT '面板展示顺序',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_name` (`name`)
) ENGINE=InnoDB AUTO_INCREMENT=74 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='表情包表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `play_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户 ID',
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `play_time` datetime NOT NULL COMMENT '本次播放时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_time` (`user_id`,`play_time`),
  KEY `idx_song` (`song_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='播放历史表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `playlist` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '歌单名称',
  `description` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '歌单简介',
  `cover_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '封面相对路径',
  `user_id` bigint NOT NULL COMMENT '创建者 ID',
  `type` tinyint NOT NULL DEFAULT '0' COMMENT '类型：0-普通歌单 1-我喜欢的音乐（每用户唯一）',
  `song_count` int NOT NULL DEFAULT '0' COMMENT '歌曲数量（冗余字段，便于列表展示）',
  `collect_count` int NOT NULL DEFAULT '0' COMMENT '被收藏次数',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：1-公开 0-私有',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  `fav_unique` bigint GENERATED ALWAYS AS (if((`type` = 1),`user_id`,NULL)) STORED COMMENT '收藏歌单唯一化生成列',
  `play_count` int NOT NULL DEFAULT '0' COMMENT '播放次数（点播放全部时+1）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_favorite` (`fav_unique`),
  KEY `idx_user` (`user_id`),
  KEY `idx_type` (`type`)
) ENGINE=InnoDB AUTO_INCREMENT=80 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌单表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `playlist_collect` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '收藏人 ID',
  `playlist_id` bigint NOT NULL COMMENT '歌单 ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_playlist` (`user_id`,`playlist_id`),
  KEY `idx_playlist` (`playlist_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='收藏歌单表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `playlist_song` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `playlist_id` bigint NOT NULL COMMENT '歌单 ID',
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '排序值（越大越靠前）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_playlist_song` (`playlist_id`,`song_id`),
  KEY `idx_song` (`song_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4070 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌单歌曲关联表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `recommend_cache` (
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
) ENGINE=InnoDB AUTO_INCREMENT=75 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推荐结果缓存（含决策路径）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `title` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '歌曲名',
  `artist` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '歌手',
  `album` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '专辑',
  `album_id` bigint DEFAULT NULL,
  `duration` int DEFAULT '0' COMMENT '时长（秒）',
  `original_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '上传时的原始文件名',
  `file_name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '落盘文件名（UUID）',
  `file_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '相对存储路径',
  `file_size` bigint NOT NULL COMMENT '文件大小（字节）',
  `file_md5` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文件 MD5（用于去重/秒传）',
  `mime_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'MIME 类型',
  `ext` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '扩展名（小写）',
  `cover_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '封面相对路径',
  `lyric_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '歌词文件（LRC）相对路径',
  `uploader_id` bigint NOT NULL COMMENT '上传者 ID（仅管理员上传，不可为空）',
  `download_count` int NOT NULL DEFAULT '0' COMMENT '下载次数',
  `play_count` int NOT NULL DEFAULT '0' COMMENT '播放次数',
  `like_count` int NOT NULL DEFAULT '0' COMMENT '喜欢数',
  `comment_count` int NOT NULL DEFAULT '0' COMMENT '评论数',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：1-正常（上架） 0-下架',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  `netease_id` bigint DEFAULT NULL COMMENT '网易云歌曲ID（导入歌词/封面的来源锚点）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_md5` (`file_md5`),
  UNIQUE KEY `uk_song_netease_id` (`netease_id`),
  KEY `idx_title` (`title`),
  KEY `idx_uploader` (`uploader_id`),
  KEY `idx_create_time` (`create_time`),
  KEY `idx_status` (`status`),
  KEY `idx_song_album_id` (`album_id`)
) ENGINE=InnoDB AUTO_INCREMENT=1203 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song_artist` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `song_id` bigint NOT NULL,
  `artist_id` bigint NOT NULL,
  `role` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'performer',
  `position` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_song_artist_role` (`song_id`,`artist_id`,`role`),
  KEY `idx_song_artist_artist` (`artist_id`)
) ENGINE=InnoDB AUTO_INCREMENT=1646 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲-歌手多对多';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song_comment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `user_id` bigint NOT NULL COMMENT '评论人 ID',
  `parent_id` bigint DEFAULT NULL COMMENT '父评论 ID（NULL=根评论，回复统一指向根评论）',
  `reply_user_id` bigint DEFAULT NULL COMMENT '被回复用户 ID（楼中楼"回复@xx"）',
  `content` varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '内容（含 [表情名] 占位符）',
  `image_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '配图相对路径（单图，可为 GIF）',
  `like_count` int NOT NULL DEFAULT '0' COMMENT '点赞数（冗余，点赞时维护）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除（删根评论=整楼隐藏）',
  PRIMARY KEY (`id`),
  KEY `idx_song_time` (`song_id`,`create_time`),
  KEY `idx_parent` (`parent_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB AUTO_INCREMENT=54 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲评论表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song_embedding` (
  `song_id` bigint NOT NULL COMMENT '歌曲 ID，一首歌当前只保留一条最新向量',
  `model` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '嵌入模型，如 BAAI/bge-m3',
  `dim` int NOT NULL COMMENT '向量维度',
  `vector` json NOT NULL COMMENT 'L2 归一化后的浮点数组',
  `content_hash` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '生成向量所用文本的 SHA-256',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`song_id`),
  KEY `idx_model` (`model`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲 BGE 向量（内容 hash 变才重算）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song_play_daily` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `song_id` bigint NOT NULL COMMENT '歌曲 ID',
  `stat_date` date NOT NULL COMMENT '统计日期',
  `play_count` int NOT NULL DEFAULT '0' COMMENT '当日播放次数',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_song_date` (`song_id`,`stat_date`),
  KEY `idx_date` (`stat_date`)
) ENGINE=InnoDB AUTO_INCREMENT=2693 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲每日播放统计（实时累加）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `song_tag` (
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
) ENGINE=InnoDB AUTO_INCREMENT=2400 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲语义标签（供推荐，不替代 song.tags 展示标签）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户名',
  `password` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密码（BCrypt）',
  `nickname` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '昵称',
  `avatar` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像路径',
  `signature` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '个性签名',
  `region` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '地区',
  `gender` tinyint NOT NULL DEFAULT '0' COMMENT '0=保密 1=男 2=女',
  `birthday` date DEFAULT NULL COMMENT '生日，仅月日年展示',
  `role` tinyint NOT NULL DEFAULT '0' COMMENT '角色：0-普通用户 1-管理员',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：1-启用 0-禁用',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `username` (`username`)
) ENGINE=InnoDB AUTO_INCREMENT=134 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_follow` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `requester_id` bigint NOT NULL COMMENT '发起方用户 ID',
  `target_id` bigint NOT NULL COMMENT '接收方用户 ID',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态：0-待对方处理 1-已互关',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_requester_target` (`requester_id`,`target_id`),
  KEY `idx_target` (`target_id`)
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='好友关系表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_profile_visibility` (
  `user_id` bigint NOT NULL,
  `field_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL,
  `visibility` tinyint NOT NULL DEFAULT '0' COMMENT '0=仅自己 1=公开',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`,`field_code`),
  KEY `idx_visibility_field` (`field_code`,`visibility`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_tag` (
  `user_id` bigint NOT NULL COMMENT '用户 ID',
  `dimension` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '标签维度，与 song_tag.dimension 同空间',
  `tag` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '兴趣标签',
  `weight` double NOT NULL DEFAULT '0' COMMENT '兴趣权重，可正可负',
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`,`dimension`,`tag`),
  KEY `idx_dim_tag_weight` (`dimension`,`tag`,`weight`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户兴趣画像（由 behavior_log 汇总）';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

