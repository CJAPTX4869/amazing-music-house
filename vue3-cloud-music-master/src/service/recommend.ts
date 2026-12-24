import service from './request';

/**
 * 新的推荐接口（后端 /api/recommend/*，需要登录）。
 * 统一把超时放到 45 秒：后端在 FastAPI 超时后会回退 Spring 初排（约 20 秒内），
 * 旧 axios 默认 15 秒会先断开，反而拿不到后端的降级结果。
 */
const RECOMMEND_TIMEOUT = 45000;

export function getRecommendGuess(limit = 10) {
  return service.get('/recommend/guess', { params: { limit }, timeout: RECOMMEND_TIMEOUT });
}

export function getRecommendDaily(limit = 30) {
  return service.get('/recommend/daily', { params: { limit }, timeout: RECOMMEND_TIMEOUT });
}

export function getRecommendSimilar(songId: number | string, limit = 20) {
  return service.get(`/recommend/similar/${songId}`, { params: { limit }, timeout: RECOMMEND_TIMEOUT });
}

export function createTempPlaylist(anchorSongId: number, limit = 19) {
  return service.post('/recommend/temp-playlist', { anchorSongId, limit }, { timeout: RECOMMEND_TIMEOUT });
}

export type RecommendStyleFilters = {
  style?: string[];
  emotion?: string[];
  scene?: string[];
  language_group?: string[];
  theme?: string[];
};

/** 风格推荐：五类 song_tag 标签筛选，同维度多选 OR / 跨维度 AND。 */
export function getRecommendStyle(filters: RecommendStyleFilters = {}, limit = 30) {
  const params: Record<string, string | number> = { limit };
  if (filters.style?.length) params.style = filters.style.join(',');
  if (filters.emotion?.length) params.emotion = filters.emotion.join(',');
  if (filters.scene?.length) params.scene = filters.scene.join(',');
  if (filters.language_group?.length) params.languageGroup = filters.language_group.join(',');
  if (filters.theme?.length) params.theme = filters.theme.join(',');
  return service.get('/recommend/style', { params, timeout: RECOMMEND_TIMEOUT });
}

/** 推荐歌单页：今日为你定制 + 系统主题歌单卡片（真实 playlist 数据）。 */
export function getRecommendPlaylists() {
  return service.get('/recommend/playlists', { timeout: RECOMMEND_TIMEOUT });
}
