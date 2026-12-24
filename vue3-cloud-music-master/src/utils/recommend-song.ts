/**
 * 后端 /api/recommend/* 返回的是完整 SongVO：
 *   { id, title, artist, album, coverUrl, duration, streamUrl, ... }
 *
 * 听歌端现有 SongList/播放队列/HeartIcon/评论跳转仍使用旧结构：
 *   { id, name, ar:[{name}], al:{name,picUrl}, dt(ms), fee, alias, ... }
 *
 * 本适配层只服务新推荐页面，不修改旧接口，也不把 SongVO 直接塞进旧组件。
 */
export function adaptRecommendSong(vo: any, reason = '') {
  return {
    ...vo,
    id: vo.id,
    name: vo.title || '未知歌曲',
    ar: [{ name: vo.artist || '未知歌手' }],
    al: {
      name: vo.album || '未知专辑',
      picUrl: vo.coverUrl || ''
    },
    dt: (vo.duration || 0) * 1000,
    // 旧播放器会用 item.fee !== 0 过滤可播歌曲；沿用旧后端 FEE_PLAYABLE=8
    fee: 8,
    alias: [],
    recommendReason: reason || ''
  };
}

export function adaptRecommendItems(items: any[] | undefined | null) {
  if (!Array.isArray(items)) return [];
  return items
    .filter((it: any) => it && it.song && it.song.id != null)
    .map((it: any) => adaptRecommendSong(it.song, it.reason || ''));
}
