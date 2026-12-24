import service from './request';

/** 歌手/专辑实体查询（后端 /api/artists、/api/albums，需要登录）。 */
export function getArtists(keyword = '', limit = 200) {
  return service.get('/artists', { params: { keyword, limit } });
}

export function getArtist(id: number | string) {
  return service.get(`/artists/${id}`, { params: { songLimit: 50, albumLimit: 24 } });
}

export function getAlbums(keyword = '', limit = 200) {
  return service.get('/albums', { params: { keyword, limit } });
}

export function getAlbum(id: number | string) {
  return service.get(`/albums/${id}`);
}
