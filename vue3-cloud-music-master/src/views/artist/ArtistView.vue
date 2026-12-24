<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { getArtist } from '@/service/artist-album';
import { adaptRecommendSong } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';

const route = useRoute();
const router = useRouter();
const mainStore = useMainStore();

const loading = ref(false);
const error = ref(false);
const notFound = ref(false);
const artist = ref<any>(null);
const songs = ref<any[]>([]);
const albums = ref<any[]>([]);
const playBusy = ref(false);
let requestSeq = 0;

const artistId = computed(() => Number(route.params.id));
const avatarChar = computed(() => [...(artist.value?.name || '歌')][0]);

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  notFound.value = false;
  try {
    const id = artistId.value;
    if (!Number.isFinite(id) || id <= 0) throw new Error('bad artist id');
    const res: any = await getArtist(id);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) {
      if (res?.data?.code === 404) notFound.value = true;
      throw new Error('artist response invalid');
    }
    const data = res.data.data;
    artist.value = data.artist;
    albums.value = Array.isArray(data.albums) ? data.albums : [];
    songs.value = mainStore.mapSongListAddLike((data.songs || []).map((vo: any) => adaptRecommendSong(vo)));
  } catch {
    if (seq === requestSeq) {
      artist.value = null;
      songs.value = [];
      albums.value = [];
      error.value = !notFound.value;
    }
  } finally {
    if (seq === requestSeq) loading.value = false;
  }
}

function fmtDuration(ms: number) {
  const s = Math.max(0, Math.floor((ms || 0) / 1000));
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

async function playAt(index: number, item: any) {
  if (playBusy.value) return;
  playBusy.value = true;
  try {
    await mainStore.initPlayList(songs.value, index, `artist-${artistId.value}`);
  } finally {
    playBusy.value = false;
  }
}

async function playAll() {
  if (!songs.value.length) return;
  await playAt(0, songs.value[0]);
}

function goAlbum(id: number) {
  if (id) router.push(`/album/${id}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(load);
watch(() => route.params.id, () => { if (route.name === 'artistDetail') load(); });
</script>

<template>
  <div class="artist-page p-6" :class="{ 'is-dark': mainStore.isDark }">
    <button class="back-btn" @click="router.back()">← 返回</button>

    <template v-if="loading">
      <div class="artist-hero skeleton-hero">
        <n-skeleton circle width="120px" height="120px" />
        <div class="skeleton-copy"><n-skeleton text :repeat="3" :sharp="false" /></div>
      </div>
      <div class="track-list">
        <div v-for="n in 5" :key="n" class="track-row skeleton-row">
          <n-skeleton width="28px" height="18px" />
          <n-skeleton width="64px" height="64px" :sharp="false" />
          <div class="skeleton-copy"><n-skeleton text :repeat="2" :sharp="false" /></div>
        </div>
      </div>
    </template>

    <n-empty v-else-if="notFound" description="歌手不存在">
      <template #extra><n-button @click="router.push('/discovery')">去发现音乐</n-button></template>
    </n-empty>

    <n-empty v-else-if="error" description="歌手信息加载失败，请重试">
      <template #extra><n-button @click="load">重试</n-button></template>
    </n-empty>

    <template v-else-if="artist">
      <header class="artist-hero">
        <div class="artist-avatar" aria-hidden="true">{{ avatarChar }}</div>
        <div class="artist-copy">
          <p class="eyebrow">歌手</p>
          <h1 class="artist-name">{{ artist.name }}</h1>
          <p class="artist-meta">{{ artist.songCount }} 首歌曲 · {{ artist.albumCount }} 张专辑</p>
          <p v-if="artist.bio" class="artist-bio">{{ artist.bio }}</p>
        </div>
        <n-button type="primary" round :loading="playBusy" :disabled="!songs.length" @click="playAll">
          ▶ 播放全部
        </n-button>
      </header>

      <section class="section-block">
        <div class="section-head">
          <h2>歌曲</h2>
          <span class="section-hint">按播放热度排序 · 双击播放</span>
        </div>
        <n-empty v-if="!songs.length" description="这位歌手暂时没有可播放歌曲" />
        <ol v-else class="track-list">
          <li v-for="(item, index) in songs" :key="item.id" class="track-row" @dblclick="playAt(index, item)">
            <span class="index">{{ String(index + 1).padStart(2, '0') }}</span>
            <div class="cover-box">
              <load-img
                loading-height="64px"
                class-name="w-16 h-16 rounded-md"
                :src="item.al?.picUrl"
                :show-message="false"
              />
              <button class="cover-play" title="播放" @click.stop="playAt(index, item)">▶</button>
            </div>
            <div class="main-info">
              <div class="title-row">
                <span class="song-title" :title="item.name">{{ item.name }}</span>
                <heart-icon
                  :id="item.id"
                  :like="item.like"
                  :size="18"
                  :like-success="(like: boolean) => onLikeSuccess(item, like)"
                />
              </div>
              <p v-if="item.albumId" class="album-line">
                <span>专辑：</span>
                <button type="button" class="album-link" @click.stop="goAlbum(item.albumId)">{{ item.al?.name || '未知专辑' }}</button>
              </p>
              <p v-else class="album-line">专辑：{{ item.al?.name || '未知专辑' }}</p>
            </div>
            <span class="duration">{{ fmtDuration(item.dt) }}</span>
          </li>
        </ol>
      </section>

      <section v-if="albums.length" class="section-block">
        <div class="section-head">
          <h2>专辑</h2>
          <span class="section-hint">{{ albums.length }} 张</span>
        </div>
        <div class="album-grid">
          <button
            v-for="album in albums"
            :key="album.id"
            type="button"
            class="album-card"
            @click="goAlbum(album.id)"
          >
            <div class="album-cover">
              <load-img
                loading-height="160px"
                class-name="w-full aspect-square rounded-xl"
                :src="album.coverUrl || ''"
                :show-message="false"
              />
            </div>
            <span class="album-name" :title="album.name">{{ album.name }}</span>
            <span class="album-meta">{{ (album.artistNames || []).join(' / ') || artist.name }} · {{ album.songCount }} 首</span>
          </button>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped lang="scss">
.artist-page { color: inherit; }
.back-btn {
  border: 0; background: transparent; color: inherit; font-size: 13px; opacity: .6;
  cursor: pointer; padding: 0 0 12px;
}
.back-btn:hover { opacity: 1; color: var(--primary, #18a058); }
.artist-hero {
  position: relative;
  display: flex;
  align-items: center;
  gap: 22px;
  padding: 26px 30px;
  margin-bottom: 22px;
  overflow: hidden;
  border-radius: 24px;
  border: 1px solid rgba(112, 168, 240, .24);
  background: linear-gradient(115deg, #e2f0ff 0%, #f0f7ff 52%, #fbfdff 100%);
}
.artist-avatar {
  flex: none;
  display: grid;
  place-items: center;
  width: 112px;
  height: 112px;
  border-radius: 50%;
  background: linear-gradient(145deg, #74a8e8, #3e6ea7);
  color: #fff;
  font-size: 46px;
  font-weight: 700;
  box-shadow: 0 10px 24px rgba(79, 122, 172, .24);
}
.artist-copy { flex: 1; min-width: 0; }
.eyebrow { margin: 0 0 4px; font-size: 12px; letter-spacing: .14em; opacity: .5; }
.artist-name { margin: 0; font-size: 29px; font-weight: 750; line-height: 1.25; word-break: break-word; }
.artist-meta { margin: 8px 0 0; font-size: 13px; opacity: .62; }
.artist-bio { margin: 6px 0 0; font-size: 12px; opacity: .58; }
.section-block { margin-bottom: 22px; }
.section-head { display: flex; align-items: baseline; gap: 12px; margin: 0 4px 8px; }
.section-head h2 { margin: 0; font-size: 17px; font-weight: 650; }
.section-hint { font-size: 12px; opacity: .45; }
.track-list { list-style: none; margin: 0; padding: 0; }
.track-row {
  display: flex; align-items: center; gap: 12px; padding: 10px 12px;
  border-radius: 12px; transition: background-color .16s ease; min-width: 0;
}
.track-row:hover { background: rgba(128, 128, 128, .10); }
.index { width: 26px; flex: none; opacity: .45; text-align: center; font-size: 13px; font-variant-numeric: tabular-nums; }
.cover-box { position: relative; flex: none; width: 64px; height: 64px; border-radius: 10px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 32px; height: 32px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .55); opacity: 0; cursor: pointer; transition: opacity .16s ease;
}
.track-row:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album-line { margin: 3px 0 0; font-size: 12px; opacity: .55; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album-link { padding: 0; border: 0; background: transparent; color: inherit; font: inherit; cursor: pointer; }
.album-link:hover { color: var(--primary, #18a058); text-decoration: underline; }
.duration { width: 48px; flex: none; font-size: 12px; opacity: .55; font-variant-numeric: tabular-nums; text-align: right; }
.album-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(168px, 1fr)); gap: 16px; padding: 2px 4px; }
.album-card {
  display: block; width: 100%; padding: 0; border: 0; border-radius: 14px;
  background: transparent; color: inherit; text-align: left; cursor: pointer;
}
.album-cover { border-radius: 14px; overflow: hidden; background: rgba(128, 128, 128, .10); }
.album-cover :deep(img) { object-fit: cover; }
.album-card:hover .album-cover { box-shadow: 0 8px 22px rgba(30, 64, 100, .18); }
.album-name { display: block; margin-top: 8px; font-size: 14px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album-meta { display: block; margin-top: 3px; font-size: 12px; opacity: .5; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.skeleton-hero { min-height: 164px; }
.skeleton-copy { flex: 1; min-width: 0; }
.skeleton-row { pointer-events: none; }
.artist-page.is-dark .artist-hero {
  border-color: rgba(140, 180, 230, .18);
  background: linear-gradient(115deg, #203552 0%, #192c44 52%, #152638 100%);
}
@media (max-width: 760px) {
  .artist-hero { flex-wrap: wrap; padding: 22px; }
  .artist-avatar { width: 84px; height: 84px; font-size: 34px; }
  .artist-copy { min-width: 160px; }
  .duration, .section-hint, .album-line { display: none; }
}
</style>
