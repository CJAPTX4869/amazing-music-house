-- 2026-12-20 artist/album entities for music_db (TEST DB 3307 ONLY)
-- song.artist / song.album text fields stay untouched (display + rollback compatibility).
CREATE TABLE IF NOT EXISTS artist (
  id BIGINT NOT NULL AUTO_INCREMENT,
  name VARCHAR(200) NOT NULL,
  normalized_name VARCHAR(200) NOT NULL,
  avatar_path VARCHAR(500) NULL,
  bio TEXT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_artist_normalized_name (normalized_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌手实体';

CREATE TABLE IF NOT EXISTS album (
  id BIGINT NOT NULL AUTO_INCREMENT,
  name VARCHAR(200) NOT NULL,
  normalized_name VARCHAR(200) NOT NULL,
  primary_artist_id BIGINT NULL,
  cover_path VARCHAR(500) NULL,
  release_year INT NULL,
  description TEXT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_album_name_primary_artist (normalized_name, primary_artist_id),
  KEY idx_album_primary_artist (primary_artist_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑实体';

CREATE TABLE IF NOT EXISTS song_artist (
  id BIGINT NOT NULL AUTO_INCREMENT,
  song_id BIGINT NOT NULL,
  artist_id BIGINT NOT NULL,
  role VARCHAR(20) NOT NULL DEFAULT 'performer',
  position INT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_song_artist_role (song_id, artist_id, role),
  KEY idx_song_artist_artist (artist_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='歌曲-歌手多对多';

CREATE TABLE IF NOT EXISTS album_artist (
  id BIGINT NOT NULL AUTO_INCREMENT,
  album_id BIGINT NOT NULL,
  artist_id BIGINT NOT NULL,
  role VARCHAR(20) NOT NULL DEFAULT 'performer',
  position INT NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uk_album_artist_role (album_id, artist_id, role),
  KEY idx_album_artist_artist (artist_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='专辑-歌手多对多';

-- song.album_id: null allowed (4 songs currently have no album text)
SET @has_col := (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='song' AND column_name='album_id');
SET @sql := IF(@has_col=0, 'ALTER TABLE song ADD COLUMN album_id BIGINT NULL AFTER album, ADD KEY idx_song_album_id (album_id)', 'SELECT ''song.album_id already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
