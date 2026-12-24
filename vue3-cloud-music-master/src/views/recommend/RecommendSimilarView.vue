<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { getRecommendSimilar } from '@/service/recommend';
import { adaptRecommendItems, adaptRecommendSong } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';

const route = useRoute();
const router = useRouter();
const mainStore = useMainStore();

const songId = computed(() => Number(route.params.songId));
const loading = ref(false);
const error = ref(false);
const notFound = ref(false);
const list = ref<any[]>([]);
const anchor = ref<any>(null);
const topTags = ref<string[]>([]);
const playBusy = ref(false);
let requestSeq = 0;

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  notFound.value = false;
  try {
    const id = songId.value;
    if (!Number.isFinite(id) || id <= 0) throw new Error('bad songId');
    const res: any = await getRecommendSimilar(id, 20);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) {
      if (res?.data?.code === 404) notFound.value = true;
      throw new Error('recommend response invalid');
    }
    const payload = res.data.data;
    anchor.value = payload.anchor ? adaptRecommendSong(payload.anchor) : null;
    topTags.value = Array.isArray(payload.topTags) ? payload.topTags : [];
    list.value = mainStore.mapSongListAddLike(adaptRecommendItems(payload.items));
  } catch {
    if (seq === requestSeq) {
      list.value = [];
      anchor.value = null;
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
    await mainStore.initPlayList(list.value, index, `recommend-similar-${songId.value}`);
  } finally {
    playBusy.value = false;
  }
}

async function playAll() {
  if (!list.value.length) return;
  await playAt(0, list.value[0]);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

function goAlbum() {
  if (anchor.value?.albumId) router.push(`/album/${anchor.value.albumId}`);
}

function goArtist() {
  if (anchor.value?.primaryArtistId) router.push(`/artist/${anchor.value.primaryArtistId}`);
}

onMounted(load);
</script>

<template>
  <div class="recommend-page p-6">
    <button class="back-btn" @click="router.back()">← 返回</button>

    <div v-if="loading" class="anchor-card skeleton-anchor">
      <n-skeleton height="96px" width="96px" :sharp="false" />
      <div class="skeleton-text"><n-skeleton text :repeat="3" :sharp="false" /></div>
    </div>

    <template v-else-if="error">
      <n-empty description="相似歌曲加载失败，请重试">
        <template #extra><n-button @click="load">重试</n-button></template>
      </n-empty>
    </template>

    <template v-else-if="notFound || !anchor">
      <n-empty description="歌曲不存在或已下架">
        <template #extra><n-button @click="router.push('/discovery')">去发现音乐</n-button></template>
      </n-empty>
    </template>

    <template v-else>
      <section class="anchor-card">
        <div class="anchor-cover">
          <load-img
            loading-height="96px"
            class-name="w-24 h-24 rounded-xl"
            :src="anchor.al?.picUrl"
            :show-message="false"
          />
        </div>
        <div class="anchor-info">
          <p class="eyebrow">相似歌曲 · 以这首歌为锚点</p>
          <h1 class="anchor-title">{{ anchor.name }}</h1>
          <p class="anchor-artist"><ArtistLinks :item="anchor" /></p>
          <p v-if="topTags.length" class="anchor-sub">贴合你的常听：{{ topTags.join(' / ') }}</p>
          <div class="anchor-jumps">
            <button v-if="anchor.albumId" type="button" class="jump-btn" @click="goAlbum">同专辑</button>
            <button v-if="anchor.primaryArtistId" type="button" class="jump-btn" @click="goArtist">更多来自歌手</button>
          </div>
        </div>
        <n-button type="primary" round :disabled="!list.length" :loading="playBusy" @click="playAll">
          ▶ 播放全部
        </n-button>
      </section>

      <div class="section-head">
        <h2>为你找到 {{ list.length }} 首相似歌曲</h2>
        <span class="hint">按 BGE 语义相似度 + 曲风 / 情绪 / 主题标签排序</span>
      </div>

      <n-empty v-if="!list.length" description="暂时没有相似的歌曲" />

      <ol v-else class="similar-list">
        <li
          v-for="(item, index) in list"
          :key="item.id"
          class="similar-row"
          @dblclick="playAt(index, item)"
        >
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
            <p class="artist"><ArtistLinks :item="item" /></p>
            <p class="reason" :title="item.recommendReason">{{ item.recommendReason || '与锚点歌曲风格或情绪相近' }}</p>
          </div>
          <span class="duration">{{ fmtDuration(item.dt) }}</span>
        </li>
      </ol>
    </template>
  </div>
</template>

<style scoped lang="scss">
.recommend-page { color: inherit; }
.back-btn {
  border: 0; background: transparent; color: inherit; font-size: 13px; opacity: .6;
  cursor: pointer; padding: 0 0 12px;
}
.back-btn:hover { opacity: 1; color: var(--primary, #18a058); }
.anchor-card {
  display: flex; align-items: center; gap: 16px; padding: 16px 18px; margin-bottom: 16px;
  border-radius: 16px; border: 1px solid rgba(128, 128, 128, .16);
  background: linear-gradient(135deg, rgba(128, 128, 128, .13), rgba(128, 128, 128, .03));
}
.anchor-cover { flex: none; width: 96px; height: 96px; border-radius: 12px; overflow: hidden; }
.anchor-cover :deep(img) { object-fit: cover; }
.anchor-info { flex: 1; min-width: 0; }
.eyebrow { margin: 0 0 6px; font-size: 12px; letter-spacing: .08em; opacity: .55; }
.anchor-title { margin: 0; font-size: 23px; font-weight: 700; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.anchor-artist { margin: 5px 0 0; font-size: 13px; opacity: .68; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.anchor-sub { margin: 5px 0 0; font-size: 12px; opacity: .5; }
.anchor-jumps { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; margin-top: 10px; }
.jump-btn {
  padding: 4px 11px; border: 1px solid rgba(128, 128, 128, .28); border-radius: 999px;
  background: transparent; color: inherit; font-size: 12px; cursor: pointer;
  transition: border-color .15s ease, color .15s ease;
}
.jump-btn:hover { border-color: var(--primary, #18a058); color: var(--primary, #18a058); }
.section-head { display: flex; align-items: baseline; gap: 12px; margin: 18px 4px 8px; }
.section-head h2 { margin: 0; font-size: 16px; font-weight: 600; }
.section-head .hint { font-size: 12px; opacity: .45; }
.similar-list { list-style: none; margin: 0; padding: 0; }
.similar-row {
  display: flex; align-items: center; gap: 12px; padding: 9px 10px; border-radius: 10px;
  transition: background-color .16s ease; min-width: 0;
}
.similar-row:hover { background: rgba(128, 128, 128, .10); }
.index { width: 26px; flex: none; opacity: .45; text-align: center; font-size: 13px; font-variant-numeric: tabular-nums; }
.cover-box { position: relative; flex: none; width: 64px; height: 64px; border-radius: 8px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 32px; height: 32px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .55); opacity: 0; cursor: pointer; transition: opacity .16s ease;
}
.similar-row:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.artist { margin: 2px 0 0; font-size: 12px; opacity: .58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.reason {
  margin: 3px 0 0; font-size: 12px; line-height: 1.4; opacity: .52;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.duration { width: 48px; flex: none; font-size: 12px; opacity: .55; font-variant-numeric: tabular-nums; text-align: right; }
.skeleton-anchor .skeleton-text { flex: 1; min-width: 0; }
@media (max-width: 760px) {
  .anchor-card { align-items: flex-start; flex-wrap: wrap; }
  .anchor-info { flex-basis: calc(100% - 120px); }
  .reason { display: none; }
  .duration { display: none; }
  .section-head { flex-direction: column; gap: 2px; }
}
</style>
