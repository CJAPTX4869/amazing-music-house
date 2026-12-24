package com.example.music.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.music.common.exception.BusinessException;
import com.example.music.common.response.Result;
import com.example.music.entity.Album;
import com.example.music.entity.Artist;
import com.example.music.entity.Song;
import com.example.music.mapper.AlbumMapper;
import com.example.music.mapper.SongMapper;
import com.example.music.security.RequireLogin;
import com.example.music.service.ArtistAlbumService;
import com.example.music.service.SongService;
import com.example.music.vo.SongVO;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 歌手/专辑实体页面接口（只读）。
 * 数据来自 artist / album / song_artist / album_artist，以及 song.album_id。
 * 旧歌曲 artist / album 字符串字段保留；页面跳转用这里的数值 ID。
 */
@RestController
@RequireLogin
@RequiredArgsConstructor
public class ArtistAlbumController {

    private final ArtistAlbumService artistAlbumService;
    private final SongService songService;
    private final AlbumMapper albumMapper;
    private final SongMapper songMapper;

    @GetMapping("/artists")
    public Result<List<Map<String, Object>>> artists(@RequestParam(required = false) String keyword,
                                                     @RequestParam(defaultValue = "200") int limit) {
        List<Artist> artists = artistAlbumService.allArtists();
        Map<Long, Integer> songCounts = new HashMap<>();
        Map<Long, Integer> albumCounts = new HashMap<>();
        Map<Long, List<Long>> songsByArtist = artistAlbumService.songIdsByAllArtists();
        Map<Long, List<Long>> albumsByArtist = artistAlbumService.albumIdsByAllArtists();
        for (Map.Entry<Long, List<Long>> e : songsByArtist.entrySet()) songCounts.put(e.getKey(), e.getValue().size());
        for (Map.Entry<Long, List<Long>> e : albumsByArtist.entrySet()) albumCounts.put(e.getKey(), e.getValue().size());
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        artists.stream()
                .filter(a -> kw.isEmpty() || (a.getName() != null && a.getName().toLowerCase().contains(kw)))
                .sorted(Comparator.comparingInt((Artist a) -> -songCounts.getOrDefault(a.getId(), 0))
                        .thenComparing(a -> a.getName() == null ? "" : a.getName()))
                .limit(Math.max(1, Math.min(limit, 500)))
                .forEach(a -> out.add(artistCard(a, songCounts.getOrDefault(a.getId(), 0),
                        albumCounts.getOrDefault(a.getId(), 0))));
        return Result.success(out);
    }

    @GetMapping("/artists/{id}")
    public Result<Map<String, Object>> artist(@PathVariable Long id,
                                              @RequestParam(defaultValue = "50") int songLimit,
                                              @RequestParam(defaultValue = "24") int albumLimit) {
        Artist artist = artistAlbumService.getArtist(id);
        if (artist == null) throw new BusinessException(404, "歌手不存在");
        List<Long> ids = artistAlbumService.songIdsOfArtist(id);
        List<Song> all = ids.isEmpty() ? List.of() : songMapper.selectBatchIds(ids);
        List<Song> online = all.stream().filter(s -> Integer.valueOf(1).equals(s.getStatus()))
                .sorted(Comparator.comparingInt((Song s) -> s.getPlayCount() == null ? 0 : s.getPlayCount()).reversed()
                        .thenComparing(Song::getId, Comparator.nullsLast(Long::compareTo))).toList();
        List<SongVO> songs = songService.convertToVO(online.subList(0, Math.min(Math.max(songLimit, 1), online.size())));
        List<Long> albumIds = artistAlbumService.albumIdsOfArtist(id);
        List<Album> albums = albumIds.isEmpty() ? List.of() : albumMapper.selectBatchIds(albumIds);
        Map<Long, List<Song>> songsByAlbum = loadSongsByAlbum(albumIds);
        Map<Long, String> artistNames = artistNames(artistAlbumService.allArtists());
        List<Map<String, Object>> albumCards = new ArrayList<>();
        albums.stream().filter(a -> !songsByAlbum.getOrDefault(a.getId(), List.of()).isEmpty())
                .limit(Math.max(1, Math.min(albumLimit, 100)))
                .forEach(a -> albumCards.add(albumCard(a, songsByAlbum.getOrDefault(a.getId(), List.of()), artistNames)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("artist", artistCard(artist, online.size(), albums.size()));
        out.put("songCount", online.size());
        out.put("songs", songs);
        out.put("albums", albumCards);
        return Result.success(out);
    }

    @GetMapping("/albums")
    public Result<List<Map<String, Object>>> albums(@RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "200") int limit) {
        List<Album> albums = artistAlbumService.allAlbums();
        Map<Long, List<Song>> songsByAlbum = loadSongsByAlbum(albums.stream().map(Album::getId).toList());
        Map<Long, String> artistNames = artistNames(artistAlbumService.allArtists());
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        albums.stream()
                .filter(a -> songsByAlbum.getOrDefault(a.getId(), List.of()).size() > 0)
                .filter(a -> {
                    if (kw.isEmpty()) return true;
                    String hay = (a.getName() == null ? "" : a.getName() + " ")
                            + artistNames.getOrDefault(a.getPrimaryArtistId(), "");
                    return hay.toLowerCase().contains(kw);
                })
                .sorted(Comparator.comparingInt((Album a) -> -songsByAlbum.getOrDefault(a.getId(), List.of()).size())
                        .thenComparing(a -> a.getName() == null ? "" : a.getName()))
                .limit(Math.max(1, Math.min(limit, 500)))
                .forEach(a -> out.add(albumCard(a, songsByAlbum.getOrDefault(a.getId(), List.of()), artistNames)));
        return Result.success(out);
    }

    @GetMapping("/albums/{id}")
    public Result<Map<String, Object>> album(@PathVariable Long id) {
        Album album = artistAlbumService.getAlbum(id);
        if (album == null) throw new BusinessException(404, "专辑不存在");
        List<Long> artistIds = artistAlbumService.artistIdsOfAlbum(id);
        if (artistIds.isEmpty() && album.getPrimaryArtistId() != null) artistIds = List.of(album.getPrimaryArtistId());
        Map<Long, String> artistNames = artistNames(artistAlbumService.allArtists());
        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .eq(Song::getAlbumId, id).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        List<SongVO> vos = songService.convertToVO(songs);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("album", albumCard(album, songs, artistNames));
        out.put("songCount", songs.size());
        out.put("songs", vos);
        return Result.success(out);
    }

    private Map<Long, List<Song>> loadSongsByAlbum(List<Long> albumIds) {
        Map<Long, List<Song>> out = new HashMap<>();
        if (albumIds == null || albumIds.isEmpty()) return out;
        List<Song> songs = songMapper.selectList(new LambdaQueryWrapper<Song>()
                .in(Song::getAlbumId, albumIds).eq(Song::getStatus, 1).orderByAsc(Song::getId));
        for (Song s : songs) out.computeIfAbsent(s.getAlbumId(), k -> new ArrayList<>()).add(s);
        return out;
    }

    private Map<Long, String> artistNames(List<Artist> artists) {
        Map<Long, String> out = new HashMap<>();
        for (Artist a : artists) out.put(a.getId(), a.getName());
        return out;
    }

    private Map<String, Object> artistCard(Artist a, int songCount, int albumCount) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", a.getId());
        map.put("name", a.getName());
        map.put("avatarPath", a.getAvatarPath());
        map.put("bio", a.getBio());
        map.put("songCount", songCount);
        map.put("albumCount", albumCount);
        return map;
    }

    private Map<String, Object> albumCard(Album a, List<Song> songs, Map<Long, String> artistNames) {
        List<Long> artistIds = artistAlbumService.artistIdsOfAlbum(a.getId());
        if (artistIds.isEmpty() && a.getPrimaryArtistId() != null) artistIds = List.of(a.getPrimaryArtistId());
        List<String> names = new ArrayList<>();
        for (Long id : artistIds) {
            String n = artistNames.get(id);
            if (StringUtils.hasText(n)) names.add(n);
        }
        Song coverSong = songs.stream().filter(s -> StringUtils.hasText(s.getCoverPath())).findFirst().orElse(null);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", a.getId());
        map.put("name", a.getName());
        map.put("primaryArtistId", a.getPrimaryArtistId());
        map.put("artistIds", artistIds);
        map.put("artistNames", names);
        map.put("coverUrl", coverSong == null ? null : "/songs/" + coverSong.getId() + "/cover");
        map.put("songCount", songs.size());
        map.put("releaseYear", a.getReleaseYear());
        return map;
    }
}
