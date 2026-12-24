<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { getAlbum } from '@/service/artist-album';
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
const album = ref<any>(null);
const songs = ref<any[]>([]);
const playBusy = ref(false);
let requestSeq = 0;

const albumId = computed(() => Number(route.params.id));
const albumArtistRows = computed(() => {
  const names: string[] = Array.isArray(album.value?.artistNames) ? album.value.artistNames : [];
  const ids: number[] = Array.isArray(album.value?.artistIds) ? album.value.artistIds : [];
  return names.map((name, index) => ({ name, id: ids[index] ?? null }));
});

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  notFound.value = false;
  try {
    const id = albumId.value;
    if (!Number.isFinite(id) || id <= 0) throw new Error('bad album id');
    const res: any = await getAlbum(id);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) {
      if (res?.data?.code === 404) notFound.value = true;
      throw new Error('album response invalid');
    }
    const data = res.data.data;
    album.value = data.album;
    songs.value = mainStore.mapSongListAddLike((data.songs || []).map((vo: any) => adaptRecommendSong(vo)));
  } catch {
    if (seq === requestSeq) {
      album.value = null;
      songs.value = [];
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
    await mainStore.initPlayList(songs.value, index, `album-${albumId.value}`);
  } finally {
    playBusy.value = false;
  }
}

async function playAll() {
  if (!songs.value.length) return;
  await playAt(0, songs.value[0]);
}

function goArtist(id: number) {
  if (id) router.push(`/artist/${id}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(load);
watch(() => route.params.id, () => { if (route.name === 'albumDetail') load(); });
</script>

<template>
  <div class="album-page p-6" :class="{ 'is-dark': mainStore.isDark }">
    <button class="back-btn" @click="router.back()">← 返回</button>

    <template v-if="loading">
      <div class="album-hero skeleton-hero">
        <n-skeleton height="168px" width="168px" :sharp="false" />
        <div class="skeleton-copy"><n-skeleton text :repeat="4" :sharp="false" /></div>
      </div>
    </template>

    <n-empty v-else-if="notFound" description="专辑不存在">
      <template #extra><n-button @click="router.push('/discovery')">去发现音乐</n-button></template>
    </n-empty>

    <n-empty v-else-if="error" description="专辑信息加载失败，请重试">
      <template #extra><n-button @click="load">重试</n-button></template>
    </n-empty>

    <template v-else-if="album">
      <header class="album-hero">
        <div class="album-cover">
          <load-img
            loading-height="168px"
            class-name="w-40 h-40 rounded-2xl"
            :src="album.coverUrl || ''"
            :show-message="false"
          />
        </div>
        <div class="album-copy">
          <p class="eyebrow">专辑</p>
          <h1 class="album-title">{{ album.name }}</h1>
          <div class="album-artists">
            <span class="artist-label">歌手</span>
            <template v-for="(person, index) in albumArtistRows" :key="person.id ?? person.name">
              <button v-if="person.id" type="button" class="artist-link" @click="goArtist(person.id)">{{ person.name }}</button>
              <span v-else>{{ person.name }}</span>
              <span v-if="index < albumArtistRows.length - 1" class="artist-sep">/</span>
            </template>
            <span v-if="!albumArtistRows.length" class="artist-fallback">未知歌手</span>
          </div>
          <p class="album-meta">{{ album.songCount }} 首歌曲<template v-if="album.releaseYear"> · {{ album.releaseYear }}</template></p>
        </div>
        <n-button type="primary" round :loading="playBusy" :disabled="!songs.length" @click="playAll">
          ▶ 播放全部
        </n-button>
      </header>

      <section class="section-block">
        <div class="section-head">
          <h2>专辑歌曲</h2>
          <span class="section-hint">双击播放</span>
        </div>
        <n-empty v-if="!songs.length" description="这张专辑暂时没有可播放歌曲" />
        <ol v-else class="track-list">
          <li v-for="(item, index) in songs" :key="item.id" class="track-row" @dblclick="playAt(index, item)">
            <span class="index">{{ String(index + 1).padStart(2, '0') }}</span>
            <div class="cover-box">
              <load-img
                loading-height="56px"
                class-name="w-14 h-14 rounded-md"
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
              <ArtistLinks :item="item" class="artist" />
            </div>
            <span class="duration">{{ fmtDuration(item.dt) }}</span>
          </li>
        </ol>
      </section>
    </template>
  </div>
</template>

<style scoped lang="scss">
.album-page { color: inherit; }
.back-btn {
  border: 0; background: transparent; color: inherit; font-size: 13px; opacity: .6;
  cursor: pointer; padding: 0 0 12px;
}
.back-btn:hover { opacity: 1; color: var(--primary, #18a058); }
.album-hero {
  display: flex;
  align-items: center;
  gap: 26px;
  padding: 26px 30px;
  margin-bottom: 22px;
  border-radius: 24px;
  border: 1px solid rgba(112, 168, 240, .24);
  background: linear-gradient(115deg, #e2f0ff 0%, #f0f7ff 52%, #fbfdff 100%);
}
.album-cover { flex: none; width: 168px; height: 168px; border-radius: 18px; overflow: hidden; box-shadow: 0 12px 26px rgba(50, 83, 124, .18); }
.album-cover :deep(img) { object-fit: cover; }
.album-copy { flex: 1; min-width: 0; }
.eyebrow { margin: 0 0 5px; font-size: 12px; letter-spacing: .14em; opacity: .5; }
.album-title { margin: 0; font-size: 27px; font-weight: 750; line-height: 1.3; word-break: break-word; }
.album-artists { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; margin-top: 12px; font-size: 14px; opacity: .82; }
.artist-label { opacity: .55; margin-right: 3px; }
.artist-link { padding: 0; border: 0; background: transparent; color: inherit; font: inherit; cursor: pointer; }
.artist-link:hover { color: var(--primary, #18a058); text-decoration: underline; }
.artist-sep { opacity: .35; }
.artist-fallback { opacity: .6; }
.album-meta { margin: 8px 0 0; font-size: 13px; opacity: .58; }
.section-block { margin-bottom: 20px; }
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
.cover-box { position: relative; flex: none; width: 56px; height: 56px; border-radius: 8px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 30px; height: 30px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .55); opacity: 0; cursor: pointer; transition: opacity .16s ease;
}
.track-row:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.artist { display: block; margin: 3px 0 0; font-size: 12px; opacity: .58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.duration { width: 48px; flex: none; font-size: 12px; opacity: .55; font-variant-numeric: tabular-nums; text-align: right; }
.skeleton-hero { min-height: 218px; }
.skeleton-copy { flex: 1; min-width: 0; }
.album-page.is-dark .album-hero {
  border-color: rgba(140, 180, 230, .18);
  background: linear-gradient(115deg, #203552 0%, #192c44 52%, #152638 100%);
}
@media (max-width: 760px) {
  .album-hero { flex-wrap: wrap; padding: 22px; gap: 16px; }
  .album-cover { width: 120px; height: 120px; }
  .album-copy { min-width: 160px; }
  .duration, .section-hint { display: none; }
}
</style>
