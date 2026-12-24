-- 酷狗曲库的豆包/人工标签台账：原始字段完整保存，供审计与后续推荐特征使用。
-- 受控标签（语种/演唱类型/风格/情绪/场景/主题/器乐）写 song_tag，source='ledger'；
-- 不受控的自由文本（能量/极性/年代/出处/版本/关键词/描述/依据/来源等）写本表，避免污染词表。
CREATE TABLE IF NOT EXISTS `song_ledger_profile` (
  `song_id` bigint NOT NULL COMMENT 'song.id',
  `ledger_seq` int DEFAULT NULL COMMENT '源台账序号',
  `source_artist` varchar(300) DEFAULT NULL COMMENT '源台账歌手',
  `source_title` varchar(300) DEFAULT NULL COMMENT '源台账歌名',
  `language_group` varchar(32) DEFAULT NULL COMMENT '台账语种',
  `vocal_type_raw` varchar(64) DEFAULT NULL COMMENT '台账演唱类型原文',
  `instruments_raw` varchar(1000) DEFAULT NULL COMMENT '台账突出器乐原文',
  `styles_raw` text COMMENT '台账曲风原文',
  `emotions_raw` text COMMENT '台账情绪原文',
  `mood_polarity` varchar(64) DEFAULT NULL COMMENT '情绪极性',
  `energy` varchar(32) DEFAULT NULL COMMENT '能量',
  `scenes_raw` text COMMENT '台账场景原文',
  `themes_raw` text COMMENT '台账主题原文',
  `era` varchar(32) DEFAULT NULL COMMENT '年代',
  `origin` text COMMENT '出处',
  `version` varchar(300) DEFAULT NULL COMMENT '版本',
  `search_keywords` text COMMENT '检索关键词',
  `summary` text COMMENT '一句话描述',
  `evidence_basis` varchar(32) DEFAULT NULL COMMENT '标签依据：联网核实/人工核实/背景未核实/规则推断',
  `sources` text COMMENT '来源链接',
  `remark` text COMMENT '备注',
  `raw_json` json DEFAULT NULL COMMENT '台账原始行 JSON',
  `mapped_json` json DEFAULT NULL COMMENT '映射后的受控标签 JSON',
  `imported_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`song_id`),
  KEY `idx_song_ledger_profile_basis` (`evidence_basis`),
  KEY `idx_song_ledger_profile_ledger_seq` (`ledger_seq`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
