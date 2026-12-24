<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { RouterLink, useRouter } from 'vue-router';
import { getRecommendDaily } from '@/service/recommend';
import { adaptRecommendItems } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';

const router = useRouter();
const mainStore = useMainStore();

const loading = ref(false);
const error = ref(false);
const list = ref<any[]>([]);
const topTags = ref<string[]>([]);
const date = ref('');
const playBusy = ref(false);
let requestSeq = 0;

const dateInfo = computed(() => {
  const d = date.value ? new Date(`${date.value}T00:00:00`) : new Date();
  if (Number.isNaN(d.getTime())) return { day: '--', month: '', weekday: '' };
  const week = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][d.getDay()];
  return {
    day: String(d.getDate()).padStart(2, '0'),
    month: String(d.getMonth() + 1).padStart(2, '0'),
    weekday: week
  };
});

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  try {
    const res: any = await getRecommendDaily(30);
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error('recommend response invalid');
    const payload = res.data.data;
    date.value = payload.date || '';
    topTags.value = Array.isArray(payload.topTags) ? payload.topTags : [];
    list.value = mainStore.mapSongListAddLike(adaptRecommendItems(payload.items));
  } catch {
    if (seq === requestSeq) {
      list.value = [];
      error.value = true;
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
    await mainStore.initPlayList(list.value, index, `recommend-daily-${date.value || 'today'}`);
  } finally {
    playBusy.value = false;
  }
}

async function playAll() {
  if (!list.value.length) return;
  await playAt(0, list.value[0]);
}

function goSimilar(item: any) {
  router.push(`/recommend/similar/${item.id}`);
}

function goAlbum(item: any) {
  if (item?.albumId) router.push(`/album/${item.albumId}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(load);
</script>

<template>
  <div class="recommend-page daily-page p-6" :class="{ 'is-dark': mainStore.isDark }">
    <header class="daily-hero">
      <div class="hero-date" aria-label="推荐日期">
        <span class="date-day">{{ dateInfo.day }}</span>
        <span class="date-sep">/</span>
        <span class="date-month">{{ dateInfo.month }}</span>
      </div>
      <div class="hero-copy">
        <div class="hero-title-row">
          <h1 class="page-title">每日推荐</h1>
          <span class="hero-badge">每天 30 首</span>
        </div>
        <p class="hero-tagline">根据你的音乐口味生成，每天 6:00 更新</p>
        <div class="hero-foot">
          <span class="hero-week">{{ dateInfo.weekday }}</span>
          <span v-if="topTags.length" class="hero-tags">
            <span class="hero-tags-label">今天偏向</span>
            <span v-for="tag in topTags" :key="tag" class="hero-tag">{{ tag }}</span>
          </span>
          <span v-else class="hero-fallback">为你准备了 30 首</span>
        </div>
      </div>
      <div class="hero-side">
        <button class="hero-play" :disabled="loading || !list.length || playBusy" @click="playAll">
          <span class="play-triangle">▶</span>
          <span>{{ playBusy ? '准备中…' : '播放全部' }}</span>
        </button>
        <div class="hero-links">
          <RouterLink to="/recommend/style" class="hero-link hero-link-strong">风格推荐</RouterLink>
          <span class="link-sep">|</span>
          <RouterLink to="/recommend/guess" class="hero-link">猜你喜欢</RouterLink>
        </div>
      </div>
    </header>

    <div v-if="loading" class="daily-list">
      <div v-for="n in 8" :key="n" class="daily-row skeleton-row">
        <n-skeleton width="28px" height="18px" />
        <n-skeleton width="64px" height="64px" :sharp="false" />
        <div class="skeleton-text"><n-skeleton text :repeat="3" :sharp="false" /></div>
      </div>
    </div>

    <n-empty v-else-if="error" description="推荐加载失败，请重试">
      <template #extra><n-button @click="load">重试</n-button></template>
    </n-empty>

    <n-empty v-else-if="!list.length" description="暂时没有合适的推荐">
      <template #extra><n-button @click="router.push('/discovery')">去发现音乐</n-button></template>
    </n-empty>

    <div v-if="!loading && !error && list.length" class="list-head">
      <span class="index">#</span>
      <span class="cover-spacer" />
      <span class="head-title">标题</span>
      <span class="album head-album">专辑</span>
      <span class="head-like">喜欢</span>
      <span class="duration">时长</span>
      <span class="similar-spacer" />
    </div>

    <ol v-if="!loading && !error && list.length" class="daily-list">
      <li
        v-for="(item, index) in list"
        :key="item.id"
        class="daily-row"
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
          </div>
          <p class="artist"><ArtistLinks :item="item" /></p>
          <p class="reason" :title="item.recommendReason">{{ item.recommendReason || '根据你的听歌偏好推荐' }}</p>
        </div>
        <button
          v-if="item.albumId"
          type="button"
          class="album album-link"
          :title="item.al?.name"
          @click.stop="goAlbum(item)"
        >{{ item.al?.name }}</button>
        <span v-else class="album" :title="item.al?.name">{{ item.al?.name }}</span>
        <span class="like-col">
          <heart-icon
            :id="item.id"
            :like="item.like"
            :size="18"
            :like-success="(like: boolean) => onLikeSuccess(item, like)"
          />
        </span>
        <span class="duration">{{ fmtDuration(item.dt) }}</span>
        <button class="similar-btn" @click.stop="goSimilar(item)">相似</button>
      </li>
    </ol>
  </div>
</template>

<style scoped lang="scss">
.daily-page {
  --hero-ink: #172b46;
  --hero-muted: #58728f;
  color: inherit;
}
.daily-hero {
  position: relative;
  isolation: isolate;
  display: flex;
  align-items: center;
  gap: 24px;
  min-height: 174px;
  margin-bottom: 18px;
  padding: 26px 32px;
  overflow: hidden;
  color: var(--hero-ink);
  border-radius: 24px;
  border: 1px solid rgba(112, 168, 240, .28);
  background: linear-gradient(115deg, #dcecff 0%, #eef6ff 50%, #f7fbff 100%);
  box-shadow: 0 12px 30px rgba(94, 147, 225, .12);
}
.daily-hero::before {
  content: '';
  position: absolute;
  z-index: -1;
  width: 300px;
  height: 300px;
  right: 7%;
  top: -190px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, .95), rgba(255, 255, 255, 0) 68%);
  pointer-events: none;
}
.daily-hero::after {
  content: '';
  position: absolute;
  z-index: -1;
  width: 180px;
  height: 180px;
  right: 20%;
  bottom: -145px;
  border-radius: 50%;
  background: rgba(194, 223, 255, .42);
  filter: blur(8px);
  pointer-events: none;
}
.hero-date {
  flex: none;
  display: flex;
  align-items: baseline;
  justify-content: center;
  gap: 7px;
  min-width: 142px;
  padding-right: 24px;
  border-right: 1px solid rgba(55, 94, 134, .16);
  line-height: 1;
}
.date-day { font-size: 64px; font-weight: 800; letter-spacing: -.05em; }
.date-sep { font-size: 27px; font-weight: 300; opacity: .38; transform: translateY(-8px); }
.date-month { font-size: 28px; font-weight: 700; letter-spacing: -.03em; }
.hero-copy { flex: 1; min-width: 0; }
.hero-title-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.page-title { margin: 0; font-size: 28px; font-weight: 750; line-height: 1.2; letter-spacing: -.02em; }
.hero-badge {
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid rgba(80, 124, 170, .16);
  background: rgba(255, 255, 255, .62);
  color: var(--hero-muted);
  font-size: 12px;
  font-weight: 500;
}
.hero-tagline { margin: 10px 0 0; font-size: 14px; opacity: .78; }
.hero-foot { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-top: 14px; font-size: 12px; }
.hero-week { padding: 3px 9px; border-radius: 999px; background: rgba(255, 255, 255, .62); color: var(--hero-muted); }
.hero-tags { display: inline-flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.hero-tags-label { color: var(--hero-muted); margin-right: 2px; }
.hero-tag,
.hero-fallback {
  padding: 3px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, .70);
  color: var(--hero-ink);
  line-height: 1.5;
}
.hero-fallback { color: var(--hero-muted); }
.hero-side { flex: none; display: flex; flex-direction: column; align-items: flex-end; gap: 14px; margin-left: auto; }
.hero-play {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 12px 22px;
  border: 0;
  border-radius: 999px;
  background: var(--primary, #18a058);
  color: #fff;
  font-size: 14px;
  font-weight: 650;
  line-height: 1;
  cursor: pointer;
  box-shadow: 0 10px 24px -12px var(--primary, #18a058);
  transition: transform .16s ease, filter .16s ease;
}
.hero-play:hover:not(:disabled) { transform: translateY(-1px); filter: brightness(1.04); }
.hero-play:disabled { opacity: .45; cursor: default; }
.play-triangle { font-size: 11px; }
.hero-links { display: flex; align-items: center; gap: 8px; font-size: 12px; }
.hero-link { color: var(--hero-muted); text-decoration: none; transition: color .15s ease; }
.hero-link:hover { color: var(--hero-ink); }
.hero-link-strong { color: var(--hero-ink); font-weight: 600; }
.link-sep { opacity: .28; }

/* 深色主题：保留浅蓝 hero 的层次，但降低亮度 */
.daily-page.is-dark .daily-hero {
  --hero-ink: #edf5ff;
  --hero-muted: #a5bcd6;
  border-color: rgba(140, 180, 230, .18);
  background: linear-gradient(115deg, #203552 0%, #192c44 52%, #152638 100%);
  box-shadow: none;
}
.daily-page.is-dark .daily-hero::before { opacity: .12; }
.daily-page.is-dark .daily-hero::after { background: rgba(67, 107, 155, .34); }
.daily-page.is-dark .hero-date { border-right-color: rgba(255, 255, 255, .13); }
.daily-page.is-dark .hero-badge,
.daily-page.is-dark .hero-week,
.daily-page.is-dark .hero-tag { background: rgba(255, 255, 255, .09); border-color: rgba(255, 255, 255, .1); color: #d6e7fb; }

.list-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 4px;
  padding: 4px 12px 8px;
  border-bottom: 1px solid rgba(128, 128, 128, .14);
  font-size: 12px;
  opacity: .52;
}
.cover-spacer { width: 64px; flex: none; }
.head-title { flex: 1; min-width: 0; }
.head-like { width: 34px; flex: none; text-align: center; }
.head-album { width: 18%; max-width: 190px; }
.similar-spacer { width: 40px; flex: none; }
.daily-list { list-style: none; margin: 0; padding: 0; }
.daily-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: 12px;
  transition: background-color .16s ease;
  min-width: 0;
}
.daily-row:hover { background: rgba(128, 128, 128, .10); }
.index {
  width: 26px;
  flex: none;
  opacity: .45;
  text-align: center;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.cover-box { position: relative; flex: none; width: 64px; height: 64px; border-radius: 10px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 32px; height: 32px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .55); opacity: 0; cursor: pointer; transition: opacity .16s ease;
}
.daily-row:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 15px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.artist { margin: 2px 0 0; font-size: 12px; opacity: .58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.reason {
  margin: 3px 0 0; font-size: 12px; line-height: 1.4; opacity: .52;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
}
.album { width: 18%; max-width: 190px; font-size: 12px; opacity: .55; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.album-link { padding: 0; border: 0; background: transparent; color: inherit; text-align: left; font-family: inherit; cursor: pointer; }
.album-link:hover { color: var(--primary, #18a058); text-decoration: underline; }
.like-col { width: 34px; flex: none; display: flex; justify-content: center; align-items: center; }
.duration { width: 48px; flex: none; font-size: 12px; opacity: .55; font-variant-numeric: tabular-nums; text-align: right; }
.similar-btn {
  flex: none; width: 40px; padding: 3px 0; border: 1px solid rgba(128, 128, 128, .3); border-radius: 999px;
  background: transparent; color: inherit; font-size: 11px; cursor: pointer; opacity: .6;
}
.similar-btn:hover { opacity: 1; border-color: var(--primary, #18a058); color: var(--primary, #18a058); }
.skeleton-row { pointer-events: none; }
.skeleton-text { flex: 1; min-width: 0; }
@media (max-width: 1050px) { .album, .head-album { display: none; } }
@media (max-width: 760px) {
  .daily-hero { align-items: flex-start; flex-wrap: wrap; gap: 16px; padding: 22px; }
  .hero-date { min-width: auto; padding-right: 16px; }
  .hero-copy { min-width: 170px; }
  .hero-side { align-items: flex-start; margin-left: 0; }
  .list-head { display: none; }
  .reason { display: none; }
  .duration { display: none; }
}
</style>
