-- AI Companion session persistence (2026-12-21)
-- Test/dev database is MySQL 3307 music_db. Never run against the 3306 system MySQL.

CREATE TABLE IF NOT EXISTS agent_conversation (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL DEFAULT '新的对话',
    scene_mode VARCHAR(20) NULL,
    state_json LONGTEXT NULL,
    summary TEXT NULL,
    last_message_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0,
    KEY idx_agent_conv_user (user_id, deleted, last_message_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_message (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(16) NOT NULL,
    content MEDIUMTEXT NULL,
    items_json LONGTEXT NULL,
    external_json LONGTEXT NULL,
    citations_json LONGTEXT NULL,
    quick_replies_json TEXT NULL,
    state_json TEXT NULL,
    meta_json TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_agent_msg_conv (conversation_id, id),
    KEY idx_agent_msg_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Long-term music memory (P1). User-owned, editable/deletable; only explicit music preferences.
CREATE TABLE IF NOT EXISTS agent_memory (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL DEFAULT 'preference',
    content VARCHAR(500) NOT NULL,
    importance DECIMAL(3,2) NOT NULL DEFAULT 0.50,
    source_message_id BIGINT NULL,
    superseded_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0,
    KEY idx_agent_mem_user (user_id, deleted, importance, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Per-user AI companion persona / voice config. Default "小奇" is auto-created by service.
CREATE TABLE IF NOT EXISTS agent_persona (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(40) NOT NULL DEFAULT '小奇',
    avatar_path VARCHAR(255) NULL,
    personality VARCHAR(1000) NULL,
    speaking_style VARCHAR(1000) NULL,
    background VARCHAR(1000) NULL,
    example_phrases VARCHAR(1000) NULL,
    voice_provider VARCHAR(30) NULL,
    voice_id VARCHAR(80) NULL,
    voice_speed DECIMAL(4,2) NULL,
    voice_pitch DECIMAL(4,2) NULL,
    is_active TINYINT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted TINYINT NOT NULL DEFAULT 0,
    KEY idx_agent_persona_user (user_id, deleted, is_active)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
