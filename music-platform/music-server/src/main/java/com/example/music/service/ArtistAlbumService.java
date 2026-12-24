package com.example.music.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.music.entity.Album;
import com.example.music.entity.AlbumArtist;
import com.example.music.entity.Artist;
import com.example.music.entity.Song;
import com.example.music.entity.SongArtist;
import com.example.music.mapper.AlbumArtistMapper;
import com.example.music.mapper.AlbumMapper;
import com.example.music.mapper.ArtistMapper;
import com.example.music.mapper.SongArtistMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.vo.SongVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.text.Normalizer;

/**
 * 歌手/专辑实体层：
 * - song_artist: 歌曲↔歌手 多对多（合唱）
 * - album_artist: 专辑↔歌手 多对多（原声带/合辑/合唱专辑）
 * - song.album_id: 歌曲→主发行专辑 一对多（同一首歌多专辑时再升级为关联表）
 *
 * 旧的 song.artist / song.album 文本保留用于展示和回滚兼容；同步只改实体关联表与 song.album_id。
 * 不调用 LLM、不删除歌曲，也不修改人工推荐标签。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ArtistAlbumService {

    private static final String ROLE_PERFORMER = "performer";
    private static final String UNKNOWN_ARTIST = "未知歌手";

    private final SongMapper songMapper;
    private final ArtistMapper artistMapper;
    private final AlbumMapper albumMapper;
    private final SongArtistMapper songArtistMapper;
    private final AlbumArtistMapper albumArtistMapper;

    /**
     * 从 song.artist / song.album 全量重建实体关联（幂等）。
     * 只在管理员手动触发或歌曲元数据变更后调用，不参与用户播放主链路。
     * 在事务里先清空关联再重建；查询看到的是旧快照或新快照，不会看到中间状态。
     */
    @Transactional(rollbackFor = Exception.class)
    public synchronized Map<String, Object> syncAll() {
        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>().orderByAsc(Song::getId));
        Map<String, Artist> artistByNorm = new HashMap<>();
        for (Artist a : artistMapper.selectList(null)) artistByNorm.put(a.getNormalizedName(), a);
        Map<String, Album> albumByKey = new HashMap<>();
        for (Album a : albumMapper.selectList(null)) {
            if (a.getNormalizedName() != null && a.getPrimaryArtistId() != null) {
                albumByKey.put(albumKey(a.getNormalizedName(), a.getPrimaryArtistId()), a);
            }
        }

        // 安全地清空重建（带 WHERE，避免被 MyBatis-Plus BlockAttackInnerInterceptor 拦截）
        songArtistMapper.delete(new LambdaQueryWrapper<SongArtist>().gt(SongArtist::getId, 0L));
        albumArtistMapper.delete(new LambdaQueryWrapper<AlbumArtist>().gt(AlbumArtist::getId, 0L));

        int newArtists = 0, newAlbums = 0, songArtistLinks = 0, albumArtistLinks = 0, withoutAlbum = 0;
        Map<Long, LinkedHashSet<Long>> artistIdsBySong = new HashMap<>();
        Map<Long, LinkedHashSet<Long>> artistsByAlbum = new LinkedHashMap<>();

        for (Song s : songs) {
            List<String> artistNames = splitArtists(s.getArtist());
            if (artistNames.isEmpty()) artistNames = List.of(UNKNOWN_ARTIST);
            List<Long> artistIds = new ArrayList<>();
            int pos = 0;
            for (String name : artistNames) {
                String norm = normalize(name);
                Artist artist = artistByNorm.get(norm);
                if (artist == null) {
                    artist = artistMapper.selectOne(new LambdaQueryWrapper<Artist>()
                            .eq(Artist::getNormalizedName, norm).last("LIMIT 1"));
                    if (artist != null) artistByNorm.put(norm, artist);
                }
                if (artist == null) {
                    artist = new Artist();
                    artist.setName(name);
                    artist.setNormalizedName(norm);
                    artistMapper.insert(artist);
                    artistByNorm.put(norm, artist);
                    newArtists++;
                }
                artistIds.add(artist.getId());
                SongArtist link = new SongArtist();
                link.setSongId(s.getId());
                link.setArtistId(artist.getId());
                link.setRole(ROLE_PERFORMER);
                link.setPosition(pos++);
                songArtistMapper.insert(link);
                songArtistLinks++;
            }
            artistIdsBySong.put(s.getId(), new LinkedHashSet<>(artistIds));

            Long albumId = null;
            if (StringUtils.hasText(s.getAlbum())) {
                String albumName = s.getAlbum().trim();
                String norm = normalize(albumName);
                Long primaryArtistId = artistIds.get(0);
                String key = albumKey(norm, primaryArtistId);
                Album album = albumByKey.get(key);
                if (album == null) {
                    album = albumMapper.selectOne(new LambdaQueryWrapper<Album>()
                            .eq(Album::getNormalizedName, norm).eq(Album::getPrimaryArtistId, primaryArtistId)
                            .last("LIMIT 1"));
                    if (album != null) albumByKey.put(key, album);
                }
                if (album == null) {
                    album = new Album();
                    album.setName(albumName);
                    album.setNormalizedName(norm);
                    album.setPrimaryArtistId(primaryArtistId);
                    album.setCoverPath(s.getCoverPath());
                    albumMapper.insert(album);
                    albumByKey.put(key, album);
                    newAlbums++;
                } else if (!StringUtils.hasText(album.getCoverPath()) && StringUtils.hasText(s.getCoverPath())) {
                    Album patch = new Album();
                    patch.setId(album.getId());
                    patch.setCoverPath(s.getCoverPath());
                    albumMapper.updateById(patch);
                    album.setCoverPath(s.getCoverPath());
                }
                albumId = album.getId();
                artistsByAlbum.computeIfAbsent(albumId, k -> new LinkedHashSet<>()).addAll(artistIds);
            } else {
                withoutAlbum++;
            }
            if (!java.util.Objects.equals(s.getAlbumId(), albumId)) {
                songMapper.update(null, new LambdaUpdateWrapper<Song>()
                        .eq(Song::getId, s.getId()).set(Song::getAlbumId, albumId));
            }
        }

        for (Map.Entry<Long, LinkedHashSet<Long>> e : artistsByAlbum.entrySet()) {
            int pos = 0;
            for (Long artistId : e.getValue()) {
                AlbumArtist link = new AlbumArtist();
                link.setAlbumId(e.getKey());
                link.setArtistId(artistId);
                link.setRole(ROLE_PERFORMER);
                link.setPosition(pos++);
                albumArtistMapper.insert(link);
                albumArtistLinks++;
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("songs", songs.size());
        stats.put("artists", artistByNorm.size());
        stats.put("albums", albumByKey.size());
        stats.put("newArtists", newArtists);
        stats.put("newAlbums", newAlbums);
        stats.put("songArtistLinks", songArtistLinks);
        stats.put("albumArtistLinks", albumArtistLinks);
        stats.put("songsWithoutAlbum", withoutAlbum);
        log.info("歌手/专辑关联重建完成：{}", stats);
        return stats;
    }

    /** 给 SongVO 补 artistIds / primaryArtistId（albumId 已由 SongVO.of(song) 填充）。 */
    public void fillSongRefs(List<SongVO> vos) {
        if (vos == null || vos.isEmpty()) return;
        Set<Long> ids = new LinkedHashSet<>();
        for (SongVO vo : vos) if (vo != null && vo.getId() != null) ids.add(vo.getId());
        if (ids.isEmpty()) return;
        List<SongArtist> links = songArtistMapper.selectList(new LambdaQueryWrapper<SongArtist>()
                .in(SongArtist::getSongId, ids).orderByAsc(SongArtist::getPosition).orderByAsc(SongArtist::getId));
        Map<Long, List<Long>> bySong = new HashMap<>();
        for (SongArtist t : links) bySong.computeIfAbsent(t.getSongId(), k -> new ArrayList<>()).add(t.getArtistId());
        for (SongVO vo : vos) {
            if (vo == null) continue;
            List<Long> artistIds = bySong.getOrDefault(vo.getId(), List.of());
            vo.setArtistIds(new ArrayList<>(artistIds));
            vo.setPrimaryArtistId(artistIds.isEmpty() ? null : artistIds.get(0));
        }
    }

    public Artist getArtist(Long id) {
        return id == null ? null : artistMapper.selectById(id);
    }

    public Album getAlbum(Long id) {
        return id == null ? null : albumMapper.selectById(id);
    }

    public List<Artist> allArtists() {
        return artistMapper.selectList(null);
    }

    public List<Album> allAlbums() {
        return albumMapper.selectList(null);
    }

    public List<Long> artistIdsOfSong(Long songId) {
        if (songId == null) return List.of();
        return songArtistMapper.selectList(new LambdaQueryWrapper<SongArtist>()
                        .eq(SongArtist::getSongId, songId).orderByAsc(SongArtist::getPosition))
                .stream().map(SongArtist::getArtistId).toList();
    }

    public List<Long> songIdsOfArtist(Long artistId) {
        if (artistId == null) return List.of();
        return songArtistMapper.selectList(new LambdaQueryWrapper<SongArtist>()
                        .eq(SongArtist::getArtistId, artistId).orderByAsc(SongArtist::getPosition))
                .stream().map(SongArtist::getSongId).distinct().toList();
    }

    public List<Long> songIdsOfAlbum(Long albumId) {
        if (albumId == null) return List.of();
        return songMapper.selectList(new LambdaQueryWrapper<Song>().eq(Song::getAlbumId, albumId)
                        .orderByAsc(Song::getId)).stream().map(Song::getId).toList();
    }

    public List<Long> artistIdsOfAlbum(Long albumId) {
        if (albumId == null) return List.of();
        return albumArtistMapper.selectList(new LambdaQueryWrapper<AlbumArtist>()
                        .eq(AlbumArtist::getAlbumId, albumId).orderByAsc(AlbumArtist::getPosition).orderByAsc(AlbumArtist::getId))
                .stream().map(AlbumArtist::getArtistId).toList();
    }

    public List<Long> albumIdsOfArtist(Long artistId) {
        if (artistId == null) return List.of();
        return albumArtistMapper.selectList(new LambdaQueryWrapper<AlbumArtist>()
                        .eq(AlbumArtist::getArtistId, artistId).orderByAsc(AlbumArtist::getPosition).orderByAsc(AlbumArtist::getId))
                .stream().map(AlbumArtist::getAlbumId).distinct().toList();
    }

    /** 全量查询：artistId → songIds（按关联位置/插入顺序，去重）。 */
    public Map<Long, List<Long>> songIdsByAllArtists() {
        Map<Long, LinkedHashSet<Long>> map = new LinkedHashMap<>();
        for (SongArtist t : songArtistMapper.selectList(new LambdaQueryWrapper<SongArtist>()
                .orderByAsc(SongArtist::getSongId).orderByAsc(SongArtist::getPosition))) {
            map.computeIfAbsent(t.getArtistId(), k -> new LinkedHashSet<>()).add(t.getSongId());
        }
        Map<Long, List<Long>> out = new LinkedHashMap<>();
        for (Map.Entry<Long, LinkedHashSet<Long>> e : map.entrySet()) out.put(e.getKey(), new ArrayList<>(e.getValue()));
        return out;
    }

    /** 全量查询：artistId → albumIds（去重）。 */
    public Map<Long, List<Long>> albumIdsByAllArtists() {
        Map<Long, LinkedHashSet<Long>> map = new LinkedHashMap<>();
        for (AlbumArtist t : albumArtistMapper.selectList(new LambdaQueryWrapper<AlbumArtist>()
                .orderByAsc(AlbumArtist::getAlbumId).orderByAsc(AlbumArtist::getPosition))) {
            map.computeIfAbsent(t.getArtistId(), k -> new LinkedHashSet<>()).add(t.getAlbumId());
        }
        Map<Long, List<Long>> out = new LinkedHashMap<>();
        for (Map.Entry<Long, LinkedHashSet<Long>> e : map.entrySet()) out.put(e.getKey(), new ArrayList<>(e.getValue()));
        return out;
    }

    /** 按、，,/拆歌手文本；不拆 &（保持组合名整体）。 */
    public static List<String> splitArtists(String raw) {
        if (!StringUtils.hasText(raw)) return List.of();
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (String part : raw.split("[、,，/]")) {
            String v = part.trim();
            if (!v.isEmpty()) values.add(v);
        }
        return new ArrayList<>(values);
    }

    public static String normalize(String name) {
        if (name == null) return "";
        String n = Normalizer.normalize(name.trim(), Normalizer.Form.NFKC).replaceAll("\\s+", " ");
        return n.toLowerCase(Locale.ROOT);
    }

    private static String albumKey(String normalizedName, Long primaryArtistId) {
        return normalizedName + "\u0000" + primaryArtistId;
    }
}
