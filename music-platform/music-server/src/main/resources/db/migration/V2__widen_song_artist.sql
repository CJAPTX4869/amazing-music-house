-- 酷狗曲库导入：存在多人合唱完整歌手串 115 字符，song.artist 原 varchar(100) 会截断。
-- 只扩宽，不改现有数据；artist 实体关联按 ArtistAlbumService.splitArtists 拆分为多条。
ALTER TABLE `song` MODIFY COLUMN `artist` varchar(255) DEFAULT NULL COMMENT '歌手展示串（多人合唱用、分隔；完整名单见 song_artist）';
