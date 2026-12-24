import { useMainStore } from '@/stores/main';
import type { Ref } from 'vue';
import useValidateVipSong from './useValidateVipSong';

export function useDbClickPlay() {
  let isLoad = false;
  return async (
    list:any[]| Ref<any[]>, playListId:string, item:any, index:number
  ) => {
    const value = useValidateVipSong(item);
    if (value) return;
    if (isLoad) return;
    const mainStore = useMainStore();
    let songList;
    if (list instanceof Array) {
      songList = list;
    } else {
      songList = list.value;
    }
    isLoad = true;
    const message = '亲爱的, 暂无版权';
    // 当前队列必须确实是这张歌单、并且包含所点的歌，才复用旧队列。
    // 否则歌单已改排序/筛选/曲目变化后，按旧下标切歌会播错歌。
    const sameQueue = mainStore.currentPlayListId === playListId
      && mainStore.playList.some((song: any) => song.id === item.id);
    // 初始化歌曲列表
    if (!mainStore.playList.length || !sameQueue) {
      await mainStore.initPlayList(
        songList, index, playListId, message
      );
    } else {
      await mainStore.changePlayIndex(index);
    }
    isLoad = false;
  };
}
