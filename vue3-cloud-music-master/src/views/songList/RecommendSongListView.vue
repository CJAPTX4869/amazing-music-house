<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useRouter } from 'vue-router';
import { getRecommendPlaylists } from '@/service/recommend';
import { adaptRecommendItems } from '@/utils/recommend-song';
import { useMainStore } from '@/stores/main';
import LoadImg from '@/components/Base/LoadImg.vue';
import HeartIcon from '@/components/common/HeartIcon.vue';
import ArtistLinks from '@/components/common/ArtistLinks.vue';

const router = useRouter();
const mainStore = useMainStore();

const loading = ref(true);
const error = ref(false);
const today = ref<any>(null);
const todaySongs = ref<any[]>([]);
const themes = ref<any[]>([]);
const showToday = ref(false);
const playBusy = ref(false);
let requestSeq = 0;

const todayTags = computed(() => Array.isArray(today.value?.tags) ? today.value.tags : []);
const todayCover = computed(() => today.value?.coverUrl || todaySongs.value[0]?.al?.picUrl || '');

async function load() {
  const seq = ++requestSeq;
  loading.value = true;
  error.value = false;
  try {
    const res: any = await getRecommendPlaylists();
    if (seq !== requestSeq) return;
    if (res?.data?.code !== 200 || !res?.data?.data) throw new Error('recommend playlists response invalid');
    const data = res.data.data;
    today.value = data.today || null;
    themes.value = Array.isArray(data.themes) ? data.themes : [];
    todaySongs.value = mainStore.mapSongListAddLike(adaptRecommendItems(data.today?.items || []));
    if (!todaySongs.value.length) showToday.value = false;
  } catch {
    if (seq === requestSeq) {
      today.value = null;
      themes.value = [];
      todaySongs.value = [];
      error.value = true;
    }
  } finally {
    if (seq === requestSeq) loading.value = false;
  }
}

async function playTodayAt(index: number, item: any) {
  if (playBusy.value) return;
  playBusy.value = true;
  try {
    await mainStore.initPlayList(todaySongs.value, index, 'recommend-playlist-today');
  } finally {
    playBusy.value = false;
  }
}

async function playToday() {
  if (!todaySongs.value.length) return;
  await playTodayAt(0, todaySongs.value[0]);
}

function goTheme(id: number) {
  if (id) router.push(`/songList/${id}`);
}

function onLikeSuccess(item: any, like: boolean) {
  item.like = like;
}

onMounted(load);
</script>

<template>
  <div class="recommend-page playlist-page p-6" :class="{ 'is-dark': mainStore.isDark }">
    <header class="playlist-head">
      <div>
        <p class="eyebrow">推荐</p>
        <h1 class="page-title">推荐歌单</h1>
        <p class="page-sub">根据你的听歌口味与标签，为你准备的歌单</p>
      </div>
    </header>

    <template v-if="loading">
      <div class="today-card skeleton-today">
        <n-skeleton height="156px" width="156px" :sharp="false" />
        <div class="skeleton-copy"><n-skeleton text :repeat="4" :sharp="false" /></div>
      </div>
      <div class="theme-grid skeleton-grid">
        <div v-for="n in 4" :key="n" class="skeleton-theme">
          <n-skeleton height="180px" width="100%" :sharp="false" />
          <n-skeleton text :repeat="2" :sharp="false" />
        </div>
      </div>
    </template>

    <n-empty v-else-if="error" description="推荐歌单加载失败，请重试">
      <template #extra><n-button @click="load">重试</n-button></template>
    </n-empty>

    <template v-else>
      <section v-if="today && todaySongs.length" class="today-card">
        <div class="today-cover">
          <load-img
            loading-height="156px"
            class-name="w-40 h-40 rounded-2xl"
            :src="todayCover"
            :show-message="false"
          />
          <button class="cover-play" title="播放今日为你定制" :disabled="playBusy" @click="playToday">▶</button>
        </div>
        <div class="today-copy">
          <p class="eyebrow">每日 6:00 更新</p>
          <h2 class="today-title">{{ today.title || '今日为你定制' }}</h2>
          <p class="today-sub">{{ today.subtitle }}</p>
          <div v-if="todayTags.length" class="today-tags">
            <span v-for="tag in todayTags" :key="tag">{{ tag }}</span>
          </div>
          <p class="today-desc">{{ today.description }}</p>
        </div>
        <div class="today-actions">
          <button class="today-play" :disabled="!todaySongs.length || playBusy" @click="playToday">
            <span>▶</span><span>{{ playBusy ? '准备中…' : '播放全部' }}</span>
          </button>
          <button type="button" class="today-toggle" @click="showToday = !showToday">
            {{ showToday ? '收起歌曲' : `查看歌曲（${todaySongs.length}）` }}
          </button>
        </div>
      </section>

      <section v-if="showToday" class="today-songs">
        <div class="section-head">
          <h2>今日定制 · {{ todaySongs.length }} 首</h2>
          <span>双击播放 · 歌曲由你的画像与每日召回生成</span>
        </div>
        <ol class="today-list">
          <li v-for="(item, index) in todaySongs" :key="item.id" class="today-row" @dblclick="playTodayAt(index, item)">
            <span class="index">{{ String(index + 1).padStart(2, '0') }}</span>
            <div class="cover-box">
              <load-img
                loading-height="56px"
                class-name="w-14 h-14 rounded-md"
                :src="item.al?.picUrl"
                :show-message="false"
              />
              <button class="row-play" title="播放" @click.stop="playTodayAt(index, item)">▶</button>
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
              <p class="reason" :title="item.recommendReason">{{ item.recommendReason || '根据你的听歌画像推荐' }}</p>
            </div>
          </li>
        </ol>
      </section>

      <section class="themes-block">
        <div class="section-head themes-head">
          <h2>主题推荐</h2>
          <span>{{ themes.length }} 张 · 每天 6:15 更新</span>
        </div>
        <n-empty v-if="!themes.length" description="还没有主题歌单，请管理员重建推荐歌单" />
        <div v-else class="theme-grid">
          <article v-for="theme in themes" :key="theme.id" class="theme-card" @click="goTheme(theme.id)">
            <div class="theme-cover">
              <load-img
                loading-height="180px"
                class-name="w-full aspect-square rounded-xl"
                :src="theme.coverUrl || ''"
                :show-message="false"
              />
              <span class="theme-count">{{ theme.songCount }} 首</span>
            </div>
            <h3 class="theme-name" :title="theme.name">{{ theme.name }}</h3>
            <p class="theme-desc" :title="theme.description">{{ theme.description }}</p>
            <div class="theme-tags">
              <span v-for="tag in (theme.tags || []).slice(0, 3)" :key="tag">{{ tag }}</span>
            </div>
          </article>
        </div>
      </section>
    </template>
  </div>
</template>

<style scoped lang="scss">
.playlist-page { color: inherit; }
.playlist-head { margin-bottom: 18px; }
.eyebrow { margin: 0 0 4px; font-size: 12px; letter-spacing: .14em; opacity: .5; }
.page-title { margin: 0; font-size: 28px; font-weight: 750; line-height: 1.2; letter-spacing: -.02em; }
.page-sub { margin: 8px 0 0; font-size: 13px; opacity: .6; }
.today-card {
  position: relative;
  display: flex;
  align-items: center;
  gap: 24px;
  padding: 26px 30px;
  overflow: hidden;
  border-radius: 24px;
  border: 1px solid rgba(112, 168, 240, .26);
  background: linear-gradient(115deg, #e2f0ff 0%, #f0f7ff 52%, #fbfdff 100%);
}
.today-card::before {
  content: '';
  position: absolute;
  width: 260px;
  height: 260px;
  right: 7%;
  top: -190px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, .95), rgba(255, 255, 255, 0) 68%);
  pointer-events: none;
}
.today-cover { position: relative; flex: none; width: 156px; height: 156px; border-radius: 16px; overflow: hidden; box-shadow: 0 12px 26px rgba(50, 83, 124, .18); }
.today-cover :deep(img) { object-fit: cover; }
.cover-play {
  position: absolute; inset: 0; margin: auto; width: 46px; height: 46px; border: 0; border-radius: 50%;
  color: #fff; background: rgba(0, 0, 0, .56); opacity: 0; cursor: pointer; transition: opacity .16s ease; font-size: 15px;
}
.today-cover:hover .cover-play, .cover-play:focus-visible { opacity: 1; }
.today-copy { flex: 1; min-width: 0; position: relative; z-index: 1; }
.today-title { margin: 0; font-size: 25px; font-weight: 750; line-height: 1.25; }
.today-sub { margin: 7px 0 0; font-size: 13px; opacity: .72; }
.today-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 11px; }
.today-tags span, .theme-tags span {
  padding: 3px 10px; border-radius: 999px; font-size: 12px;
  background: rgba(255, 255, 255, .68); color: #31506f;
}
.today-desc { margin: 8px 0 0; font-size: 12px; opacity: .55; }
.today-actions { flex: none; display: flex; flex-direction: column; align-items: flex-end; gap: 9px; position: relative; z-index: 1; }
.today-play {
  display: inline-flex; align-items: center; gap: 8px; padding: 12px 22px; border: 0; border-radius: 999px;
  background: var(--primary, #18a058); color: #fff; font-size: 14px; font-weight: 650; cursor: pointer;
  box-shadow: 0 10px 24px -12px var(--primary, #18a058);
}
.today-play:disabled { opacity: .45; cursor: default; }
.today-play span:first-child { font-size: 11px; }
.today-toggle { padding: 5px 10px; border: 0; background: transparent; color: inherit; font-size: 12px; opacity: .66; cursor: pointer; }
.today-toggle:hover { opacity: 1; color: var(--primary, #18a058); }
.today-songs { margin-top: 18px; }
.section-head { display: flex; align-items: baseline; gap: 12px; margin: 0 4px 8px; }
.section-head h2 { margin: 0; font-size: 17px; font-weight: 650; }
.section-head span { font-size: 12px; opacity: .45; }
.themes-block { margin-top: 24px; }
.themes-head { margin-bottom: 12px; }
.today-list { list-style: none; margin: 0; padding: 0; }
.today-row { display: flex; align-items: center; gap: 12px; padding: 9px 12px; border-radius: 12px; min-width: 0; }
.today-row:hover { background: rgba(128, 128, 128, .10); }
.index { width: 26px; flex: none; opacity: .45; text-align: center; font-size: 13px; font-variant-numeric: tabular-nums; }
.cover-box { position: relative; flex: none; width: 56px; height: 56px; border-radius: 8px; overflow: hidden; }
.cover-box :deep(img) { object-fit: cover; }
.row-play { position: absolute; inset: 0; margin: auto; width: 28px; height: 28px; border: 0; border-radius: 50%; color: #fff; background: rgba(0,0,0,.55); opacity: 0; cursor: pointer; }
.today-row:hover .row-play, .row-play:focus-visible { opacity: 1; }
.main-info { flex: 1; min-width: 0; }
.title-row { display: flex; align-items: center; gap: 8px; min-width: 0; }
.song-title { font-weight: 600; font-size: 14px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.artist { margin: 2px 0 0; font-size: 12px; opacity: .58; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.reason { margin: 3px 0 0; font-size: 12px; line-height: 1.4; opacity: .5; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.theme-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(190px, 1fr)); gap: 18px 18px; padding: 0 4px; }
.theme-card { min-width: 0; cursor: pointer; }
.theme-cover { position: relative; border-radius: 14px; overflow: hidden; background: rgba(128,128,128,.10); }
.theme-cover :deep(img) { object-fit: cover; transition: transform .22s ease; }
.theme-card:hover .theme-cover { box-shadow: 0 10px 26px rgba(30, 64, 100, .18); }
.theme-card:hover .theme-cover :deep(img) { transform: scale(1.025); }
.theme-count {
  position: absolute; right: 8px; bottom: 8px; padding: 3px 8px; border-radius: 999px;
  background: rgba(0, 0, 0, .48); color: #fff; font-size: 11px;
}
.theme-name { margin: 9px 0 0; font-size: 15px; font-weight: 650; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.theme-desc { margin: 4px 0 0; font-size: 12px; opacity: .55; line-height: 1.5; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.theme-tags { display: flex; gap: 5px; flex-wrap: wrap; margin-top: 7px; }
.theme-tags span { background: rgba(128,128,128,.10); color: inherit; opacity: .7; padding: 2px 8px; font-size: 11px; }
.skeleton-today { min-height: 208px; }
.skeleton-copy { flex: 1; min-width: 0; }
.skeleton-grid { margin-top: 24px; }
.skeleton-theme { min-width: 0; }
.playlist-page.is-dark .today-card { border-color: rgba(140, 180, 230, .18); background: linear-gradient(115deg, #203552 0%, #192c44 52%, #152638 100%); }
.playlist-page.is-dark .today-card::before { opacity: .12; }
.playlist-page.is-dark .today-tags span { background: rgba(255,255,255,.09); color: #d6e7fb; }
.playlist-page.is-dark .theme-tags span { background: rgba(255,255,255,.09); color: #cbd8e8; }
@media (max-width: 800px) {
  .today-card { flex-wrap: wrap; padding: 22px; gap: 16px; }
  .today-cover { width: 112px; height: 112px; }
  .today-copy { min-width: 160px; }
  .today-actions { align-items: flex-start; width: 100%; flex-direction: row; align-items: center; }
  .theme-grid { grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 14px; }
  .reason { display: none; }
}
</style>
