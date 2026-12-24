-- 修正历史备份里已失真的冗余计数（纯数据修复，可重复执行）
-- 适用：音乐库恢复后，song.comment_count/like_count、playlist.song_count/collect_count
-- 与真实关系表不一致（例如备份里评论计数合计 18，但仅 1 条存活评论；喜欢数 168，但仅 49 条收藏关系）。
-- 用法：mysql -u root -p --default-character-set=utf8mb4 music_db < repair-redundant-counts.sql

USE music_db;

-- 1) 歌曲评论数 = 存活根/回复评论总数（song_comment.deleted=0）
UPDATE song s
LEFT JOIN (
  SELECT song_id, COUNT(*) AS cnt
  FROM song_comment
  WHERE deleted = 0
  GROUP BY song_id
) c ON c.song_id = s.id
SET s.comment_count = IFNULL(c.cnt, 0);

-- 2) 歌曲喜欢数 = 仍存活的「我喜欢的音乐」(playlist.type=1) 关联数
UPDATE song s
LEFT JOIN (
  SELECT ps.song_id, COUNT(*) AS cnt
  FROM playlist_song ps
  JOIN playlist p ON p.id = ps.playlist_id AND p.type = 1 AND p.deleted = 0
  GROUP BY ps.song_id
) f ON f.song_id = s.id
SET s.like_count = IFNULL(f.cnt, 0);

-- 3) 歌单歌曲数 = 仍存活歌曲的关联数
UPDATE playlist p
LEFT JOIN (
  SELECT ps.playlist_id, COUNT(*) AS cnt
  FROM playlist_song ps
  JOIN song s ON s.id = ps.song_id AND s.deleted = 0
  GROUP BY ps.playlist_id
) ps ON ps.playlist_id = p.id
SET p.song_count = IFNULL(ps.cnt, 0);

-- 4) 歌单被收藏数 = playlist_collect 关系数
UPDATE playlist p
LEFT JOIN (
  SELECT playlist_id, COUNT(*) AS cnt
  FROM playlist_collect
  GROUP BY playlist_id
) pc ON pc.playlist_id = p.id
SET p.collect_count = IFNULL(pc.cnt, 0);

-- 5) 评论点赞数 = comment_like 关系数
UPDATE song_comment c
LEFT JOIN (
  SELECT comment_id, COUNT(*) AS cnt
  FROM comment_like
  GROUP BY comment_id
) l ON l.comment_id = c.id
SET c.like_count = IFNULL(l.cnt, 0);
