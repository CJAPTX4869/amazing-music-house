import qs from 'qs';
import service from './request';
// 推荐歌曲
export function getRecommendSong() {
  // 无数据源，映射为新歌速递
  return service.get('/top/song?type=0');
}
/**
 * 最新音乐（新 song_tag 筛选）
 * - 全部：按创建时间倒序最新100首
 * - vocalType：歌曲 / 纯音乐 / 其他
 * - languageGroup：华语 / 粤语 / 闽南语 / 日语 / 韩语 / 欧美 / 东南亚语言 / 南亚语言 / 俄语 / 其他/未知
 * 后端数据源是 song_tag，不再读旧 song.tags。
 */
export interface LatestMusicFilter {
  vocalType?: string;
  languageGroup?: string;
  limit?: number;
}

export function getTopSong(filter: LatestMusicFilter = {}) {
  const params: Record<string, string | number> = {};
  if (filter.vocalType) params.vocalType = filter.vocalType;
  if (filter.languageGroup) params.languageGroup = filter.languageGroup;
  if (filter.vocalType || filter.languageGroup) {
    params.limit = filter.limit || 100;
  } else {
    params.category = 'latest100';
    params.limit = filter.limit || 100;
  }
  return service.get('/top/song', { params });
}
// 我喜欢的音乐列表
export function getLikeList(uid: number) {
  const query = qs.stringify({
    uid,
  });
  return service.get(`/likelist?${query}`);
}
// 获取音乐url
export function getMusicUrl(id:string) {
  const query = qs.stringify({
    level:'standard',
    id
  });
  return service.get('/song/url/v1?'+query);
}
// 获取歌词
export function getLyric(id:string) {
  return service.get('/lyric/new?id='+id);
}
// 获取逐字歌词
export function getNewLyric(id:string) {
  return service.get('/lyric/new?id='+id);
}
// 检查音乐是否可用
export function checkMusic(id:string) {
  return service.get('/check/music?id='+id);
}
// 喜欢音乐
export function likeMusic(id:number, like:boolean) {
  return service.get(`/like?id=${id}&like=${like}`); 
}
