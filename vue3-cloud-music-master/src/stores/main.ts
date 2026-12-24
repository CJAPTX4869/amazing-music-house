/* eslint-disable consistent-return */
import { checkMusic, getMusicUrl, getNewLyric, translateTexts } from '@/service';
import { formateSongsAuthor, getNextIndex, getPrevIndex } from '@/utils';
import { normalizeHex } from '@/utils/color';
import { extractTranslatableLines, synthesizeTlyric } from '@/utils/lyric';
import type { AnyObject } from 'env';
import { cloneDeep, isUndefined, shuffle } from 'lodash';
import { darkTheme } from 'naive-ui';
import { defineStore } from 'pinia';
import state, { type playMode } from './state';

export const useMainStore = defineStore({
  id: 'main',
  state: () => state,
  getters: {
    activeTheme(state) {
      return state.theme === 'dark'
        ? darkTheme
        : null;
    },
    isActiveDarkTheme(state) {
      return state.theme === 'dark';
    },
    likeSongsIndexMap(state) {
      const map: { [key: number]: number } = Object.create(null);
      state.likeSongs.forEach((item: number, index: number) => {
        map[item] = index;
      });
      return map;
    },
    currentPlaySong(state) {
      return state.playList[state.currentPlayIndex];
    },
    playListCount(state) {
      return state.playList.length;
    },
    isDark(state) {
      return state.theme === 'dark';
    }
  },
  actions: {
    toggleTheme() {
      const theme = this.theme === 'dark'
        ? 'light'
        : 'dark';
      this.changeTheme(theme);
    },
    changeTheme(theme: 'dark' | 'light') {
      if (theme === 'dark') {
        document.documentElement.classList.add('dark');
        document.documentElement.style.colorScheme = 'dark';
      } else {
        document.documentElement.classList.remove('dark');
        document.documentElement.style.colorScheme = '';
      }
      // 设置网页的配色方案为dark 
      this.theme = theme;
      localStorage.theme = theme;
    },
    initDocumentTheme() {
      if (this.theme === 'dark') {
        document.documentElement.classList.add('dark');
        document.documentElement.style.colorScheme = 'dark';
      } else {
        document.documentElement.classList.remove('dark');
        document.documentElement.style.colorScheme = '';
      }
    },
    setLikeList(data: number[]) {
      this.likeSongs = data;
      localStorage.likeSongs = JSON.stringify(data);
    },
    removeLikeList(id: number) {
      this.likeSongs = this.likeSongs.filter((item: number) => item !== id);
      localStorage.likeSongs = JSON.stringify(this.likeSongs);
    },
    removeAllLikeList() {
      this.likeSongs = [];
      localStorage.likeSongs = JSON.stringify(this.likeSongs);
    },
    addLikeList(id: number) {
      this.likeSongs.push(id);
      localStorage.likeSongs = JSON.stringify(this.likeSongs);
    },
    hasLikeSong(id: number) {
      return !!this.likeSongs[this.likeSongsIndexMap[id]];
    },
    updatePrimaryColorMap(id:string,color:string){
      this.primaryColorMap[id] = color;
      localStorage.primaryColorMap = JSON.stringify(this.primaryColorMap);
    },
    mapSongListAddLike(data: any[]) {
      return data.map((item, index) => {
        if (this.likeSongs) {
          const hasLike = this.hasLikeSong(item.id);
          item.like = hasLike;
        } else {
          item.like = false;
        }
        item.formatAuthor = item.ar ? formateSongsAuthor(item.ar) :'';
        item.key = index;
        return item;
      });
    },
    // updatePlayList(  data: any[]){
    //   // this.playList = data.filter(item => item.fee !== 0);
    //   //  localStorage.rawPlayList = JSON.stringify(cloneDeep(this.playList));
    //   // localStorage.playList = JSON.stringify(this.playList);
    // },
    // 初始化播放 列表
    async initPlayList(
      data: any[], index = 0, playListId: string,_message?:string
    ) {
      // 如果没有获取url, 则获取歌曲url
      if (!data[index]?.url) {
        const res = await this.setMusicData({ data, id: data[index]?.id, index: index });
        if (!res.success) return;
      }
      // 过滤掉无音源歌曲
      this.playList = data.filter(item => item.fee !== 0);
      this.initPlayListPrevAndNextIndex();
      localStorage.rawPlayList = JSON.stringify(cloneDeep(this.playList));
      this.currentPlayIndex = index;
      this.playListIdList = [playListId];
      this.currentPlayListId = playListId;
      localStorage.currentPlayIndex = index;
      localStorage.playListIdList = JSON.stringify(this.playListIdList);
      localStorage.playList = JSON.stringify(this.playList);
      localStorage.currentPlayListId = playListId;
      if (this.playMode === 'random') {
        this.shufflePlayList();
      }
      this.changePlaying(true);
    },
    resetPlayList() {
      this.playList = [];
      this.playListIdList = [];
      this.currentPlayIndex = 0;
      localStorage.currentPlayIndex = 0;
      localStorage.playList = JSON.stringify(this.playList);
      localStorage.playListIdList = JSON.stringify(this.playList);
      localStorage.currentPlayListId = '';
      this.currentPlayListId = '';
      this.playMode = 'order';
    },
    addPlaylist(list: any[], id: string) {
      this.playList = [...this.playList, ...list];
      this.playListIdList.push(id);
      // 随机模式下 playList 是乱序副本，rawPlayList 保存顺序原始队列；新增歌曲也要进入它，
      // 否则切回顺序模式时会被旧 rawPlayList 覆盖掉。
      if (this.playMode === 'random') {
        try {
          const raw = JSON.parse(localStorage.rawPlayList || 'null');
          localStorage.rawPlayList = JSON.stringify(Array.isArray(raw) ? [...raw, ...list] : cloneDeep(this.playList));
        } catch {
          localStorage.rawPlayList = JSON.stringify(cloneDeep(this.playList));
        }
      } else {
        localStorage.rawPlayList = JSON.stringify(cloneDeep(this.playList));
      }
      localStorage.playList = JSON.stringify(this.playList);
      // V3.1 修复：新增歌曲后原有 prev/next 相邻索引可能越界/错位，重算保证切歌正确
      this.initPlayListPrevAndNextIndex();
    },
    // 切换播放音乐
    async changePlayIndex(index: number) {
      let target = this.playList[index];
      // 无音源 跳过
      if (target['fee'] === 0) return;
      
      // 如果没有获取url, 则获取歌曲url
      if (target && !target.url) {
        const res = await this.setMusicData({ data: this.playList, id: target.id, index, });
        if (!res.success) return { success: false };
      }
      // find origin song
      if (this.playMode === 'random' && target.id) {
        let index = this.playList.findIndex(item => item.id === target.id);
        this.currentPlayIndex = index;
        localStorage.currentPlayIndex = index;
      } else {
        this.currentPlayIndex = target ? this.playList.findIndex(item => item.id === target.id) : index;
        localStorage.currentPlayIndex = this.currentPlayIndex;
      }
      localStorage.playList = JSON.stringify(this.playList);
      this.changePlaying(true);
    },
    // 切换播放模式
    changePlayMode(mode: playMode) {
      this.playMode = mode;
      localStorage.playMode = mode;
      if (mode === 'random') {
        this.shufflePlayList();
      } else {
        // 修复：空播放列表时 currentPlaySong 为 undefined，原实现取 .id 会抛 TypeError
        if (!this.currentPlaySong) return;
        const currentPlaySong = cloneDeep(this.currentPlaySong);
        // V3.1 修复：rawPlayList 可能不存在（从未随机播放过）或已被手工改坏；
        // 且当前歌可能不在原始列表中（随机期间新增）——两种情况都不切换列表，仅重算索引
        let rawPlayList: any[] | null = null;
        try {
          rawPlayList = JSON.parse(localStorage.rawPlayList) as any[];
        } catch {
          rawPlayList = null;
        }
        if (!Array.isArray(rawPlayList) || rawPlayList.length === 0) {
          this.initPlayListPrevAndNextIndex();
          return;
        }
        const newCurrentPlayIndex = rawPlayList.findIndex(item => item.id === currentPlaySong.id);
        if (newCurrentPlayIndex < 0) {
          this.initPlayListPrevAndNextIndex();
          return;
        }
        rawPlayList[newCurrentPlayIndex] = currentPlaySong;
        this.playList = rawPlayList;
        this.initPlayListPrevAndNextIndex();
        this.currentPlayIndex = newCurrentPlayIndex;
        localStorage.currentPlayIndex = this.currentPlayIndex;
        localStorage.playList = JSON.stringify(rawPlayList);
      }
    },
    // 切换播放状态
    changePlaying(playing: boolean) {
      this.playing = playing;
    },
    // 切换下一首
    async toggleNext(index?: number) {
      // 修复：播放列表为空时 currentPlaySong 为 undefined，原实现直接取 .nextIndex 会抛 TypeError
      if (!this.currentPlaySong) return { success: false };
      let nextIndex;
      if (!isUndefined(this.currentPlaySong.nextIndex)) {
        nextIndex = this.currentPlaySong.nextIndex
      } else {
        nextIndex = isUndefined(index) ? getNextIndex(this.currentPlayIndex, this.playListCount - 1) : index
      }
      this.currentPlayIndex = nextIndex;
      localStorage.currentPlayIndex = nextIndex;
      localStorage.playList = JSON.stringify(this.playList);
      this.changePlaying(true);
     
    },
    // 切换上一首
    async togglePrev(index?: number) {
      // 修复：同 toggleNext，空列表时先判空
      if (!this.currentPlaySong) return { success: false };
      let prevIndex;
      if (!isUndefined(this.currentPlaySong.prevIndex)) {
        prevIndex = this.currentPlaySong.prevIndex
      } else {
        // 修正：此前误用 getNextIndex，导致 prevIndex 缺失时「上一首」变成前进
        prevIndex = isUndefined(index) ? getPrevIndex(this.currentPlayIndex, this.playListCount - 1) : index
      }
    
      this.currentPlayIndex = prevIndex;
      localStorage.currentPlayIndex = prevIndex;
      localStorage.playList = JSON.stringify(this.playList);
      this.changePlaying(true);
      return { success: true };
    },
    // 插入播放
    async insertPlay(value: any) {
      const index = this.playList.findIndex(item => item?.id === value.id);
      value.like = this.hasLikeSong(value.id);
      // 未添加则插入
      if (index === -1) {
        this.playList.splice(
          this.currentPlayIndex + 1, 0, value
        );
        const insertIndex = this.playList.findIndex((item: any) => item.id === value.id);
        localStorage.playList = JSON.stringify(this.playList);
        // change origin data
        localStorage.rawPlayList = JSON.stringify(cloneDeep(this.playList));
        this.changePlayIndex(insertIndex, value);
        this.initPlayListPrevAndNextIndex();
      } else {
        this.changePlayIndex(index, value);
      }
    },
    updatePlayListLike(like: boolean, index?: number) {
      const resultIndex = index
        ? index
        : this.currentPlayIndex;
      this.playList[resultIndex].like = like;
      localStorage.playList = JSON.stringify(this.playList);
    },
    async setMusicData(options: {
      data: any[], id: string, index: number, message?: string;
      showMessage?: boolean;
    }): Promise<any> {
      const { data, id, index, message = '亲爱的,暂无版权!为你自动跳过此首歌曲', showMessage = true } = options;
      const result: AnyObject = {};
      showMessage && window.$message.loading('获取歌曲数据中...', { duration: 0 });
      try {
        // 检查歌曲是否可用
        const checkRes = await checkMusic(id) as any;
        if (!checkRes.musicSuccess && !checkRes?.data?.success) {
          window.$message.destroyAll();
          showMessage && window.$message.info(message);
          return { success: false };
        }
      } catch (error: any) {
        window.$message.destroyAll();
        // 捕获错误
        if (error.response) {
          // 服务器响应的状态码不在 2xx 范围内
          console.log('错误状态码:', error.response.status);
          console.log('错误数据:', error.response.data);
          
          showMessage && window.$message.info(error.response.data.message);
        } else if (error.request) {
          // 请求已发出，但没有收到响应
          console.log('请求没有收到响应:', error.request,showMessage);
          showMessage && window.$message.info('获取数据异常');
        } else {
          // 其他错误
          console.log('错误信息:', error.message);
          showMessage && window.$message.info('亲爱的,暂无版权');
        }
        return { success: false };
      }
      // 获取音乐url
      const res = await getMusicUrl(id);
      // 无版权/需付费的歌曲：接口可能返回 code=200 但 url 为 null，
      // 原实现会拼出 'null?id=xxx' 交给 audio 播放，表现为「点了没反应」且无提示
      if (res.data.code === 200 && res.data.data?.[0]?.url) {
        result.url = res.data.data[0].url + '?id=' + id;
      } else {
        showMessage && window.$message.warning('该歌曲暂无版权或暂时无法播放');
        return { success: false };
      }
      // 获取歌曲歌词
      const lyricRes = await getNewLyric(id);
      if (res.data.code === 200) {
        result.lyric = lyricRes.data?.lrc?.lyric;
        // V3.1 修复：先判空再 includes —— 歌词接口异常返回 undefined 时原写法会抛错导致切歌中断
        if (!result.lyric || result.lyric.includes('纯音乐，请欣赏')) {
          result.isNotLyric = true;
        } else {
          result.isNotLyric = false;
        }
        result.tlyric = lyricRes.data?.tlyric?.lyric;
        if(lyricRes.data?.yrc?.lyric){
          result.yrcLyric = lyricRes.data?.yrc?.lyric;
        }
      } else {
        console.log('获取歌词失败');
        window.$message.error('获取歌词失败!');
      }
      result.isLoading = false;
      window.$message.destroyAll();
      showMessage && window.$message.success('获取成功');
      data[index] = {
        ...data[index],
        ...result
      };
      // V3.3 歌词自动翻译：官方 tlyric 为空且开关开启时，异步补译文（不阻塞切歌）。
      // 失败静默降级（后端多供应商链 + 缓存兜底），成功后 computed 自动重算显示。
      if (!result.tlyric && result.lyric && !result.isNotLyric && this.autoTranslateLyric) {
        this.autoTranslateSongLyric(data[index], result.lyric);
      }
      return { success: true };
    },
    // 歌词自动翻译：调后端 /translate（多供应商降级链 + MySQL 缓存），
    // 译文按原时间戳合成 tlyric 字符串回填歌曲对象 —— MusicLyric.vue 现有渲染零改动
    async autoTranslateSongLyric(song: AnyObject, lyric: string) {
      try {
        if (!song || song.tlyric) return;
        const lines = extractTranslatableLines(lyric);
        // 全是纯音乐/标签行则无需翻译
        if (!lines.length) return;
        const res = await translateTexts(lines) as any;
        // 后端业务错误返回 HTTP 200（code=1008 = 上游全部失败），按 code 判定并静默跳过
        const translations: string[] | undefined = res.data?.data?.translations;
        if (res.data?.code !== 200 || !Array.isArray(translations) || !translations.length) return;
        if (song.lyric !== lyric) return;
        song.tlyric = synthesizeTlyric(lyric, translations);
        if (song.tlyric) {
          // 与 playList 的既有持久化模式一致，让译文随播放列表落 localStorage
          localStorage.playList = JSON.stringify(this.playList);
        }
      } catch {
        // 翻译失败不影响播放主流程：无译文行只是暂缺，不影响切歌与渲染
      }
    },
    // 自动翻译歌词开关（默认开）：持久化见 state.ts 的 initState('autoTranslateLyric', true)
    setAutoTranslateLyric(value: boolean) {
      this.autoTranslateLyric = !!value;
      localStorage.autoTranslateLyric = JSON.stringify(!!value);
    },
    setMySubscribeSongList(list: any[]) {
      this.mySubscribeSongList = list;
      localStorage.mySubscribeSongList = JSON.stringify(list);
    },
    addSearchHistory(value: string) {
      const v = (value ?? '').trim();
      if (!v) return;                                  // 空串/纯空格不入历史
      const i = this.searchHistory.indexOf(v);
      if (i !== -1) this.searchHistory.splice(i, 1);   // 重复搜索：删旧值
      this.searchHistory.unshift(v);                   // 最新搜索置顶
      if (this.searchHistory.length > 20) {            // 上限 20 条
        this.searchHistory.length = 20;
      }
      localStorage.searchHistory = JSON.stringify(this.searchHistory);
    },
    removeSearchHistory(index: number) {
      this.searchHistory.splice(index, 1);
      localStorage.searchHistory = JSON.stringify(this.searchHistory);
    },
    clearSearchHistory() {
      this.searchHistory = [];
      localStorage.searchHistory = JSON.stringify([]);
    },
    setShowMusicDetail(value: boolean) {
      this.showMusicDetail = value;
    },
    // 设置自定义背景（dataURL 或网络 URL）
    setAppBackground(image: string) {
      this.appBgImage = image;
      try {
        localStorage.appBgImage = image;
      } catch (e) {
        // localStorage 配额不足：本次会话内仍生效，刷新后失效
        window.$message?.warning('背景图过大，本次生效但刷新后会丢失，请换一张更小的图片');
      }
    },
    // 设置背景遮罩强度（0-100）
    setAppBgMask(value: number) {
      this.appBgMask = value;
      localStorage.appBgMask = String(value);
    },
    // 清除自定义背景
    clearAppBackground() {
      this.appBgImage = '';
      localStorage.removeItem('appBgImage');
    },
    // 播放页背景层不透明度（0-100）：只动播放页，不影响主页自定义背景与遮罩
    setPlayerBgOpacity(value: number) {
      const num = Number(value);
      const result = Number.isFinite(num)
        ? Math.min(100, Math.max(0, Math.round(num)))
        : 55;
      this.playerBgOpacity = result;
      localStorage.playerBgOpacity = String(result);
    },
    // 播放页歌词字体颜色：传空串表示恢复「跟随主题」
    setPlayerLyricColor(value: string) {
      if (!value) {
        this.playerLyricColor = '';
        localStorage.playerLyricColor = '';
        return;
      }
      const normalized = normalizeHex(value);
      if (!normalized) {
        window.$message?.warning('颜色格式无效');
        return;
      }
      this.playerLyricColor = normalized;
      localStorage.playerLyricColor = normalized;
    },
    // 设置主题主色（hex）：持久化 + 供 App.vue 派生 CSS 变量与 Naive UI themeOverrides
    setPrimaryColor(color: string) {
      const normalized = normalizeHex(color);
      if (!normalized) {
        window.$message?.warning('颜色格式无效');
        return;
      }
      this.primaryColor = normalized;
      localStorage.primaryColor = normalized;
    },
    // 恢复默认主题绿
    resetPrimaryColor() {
      this.setPrimaryColor('#18a058');
    },
    toggleShowMusicDetail() {
      this.showMusicDetail = !this.showMusicDetail;
    },
    initPlayListPrevAndNextIndex() {
      const max = this.playListCount - 1;
      this.playList.forEach((item, index) => {
        const nextIndex = getNextIndex(index, max);
        const prevIndex = getPrevIndex(index, max);
        item.nextIndex = nextIndex;
        item.prevIndex = prevIndex;
      });
      localStorage.playList = JSON.stringify(this.playList);
    },
    shufflePlayList() {
      // 修复：空列表时先返回，避免取 currentPlaySong.id 抛错
      if (!this.currentPlaySong || !this.playList.length) return;
      const currentPlaySong = cloneDeep(this.currentPlaySong);
      const shufflePlayList = shuffle(cloneDeep(this.playList));
      const newCurrentPlayIndex = shufflePlayList.findIndex(item => item.id === currentPlaySong.id);
      shufflePlayList.splice(newCurrentPlayIndex, 1);
      shufflePlayList.unshift(currentPlaySong);
      this.playList = shufflePlayList;
      this.initPlayListPrevAndNextIndex();
      this.currentPlayIndex = 0;
      localStorage.currentPlayIndex = 0;
      localStorage.playList = JSON.stringify(shufflePlayList);
    }
  }
});
