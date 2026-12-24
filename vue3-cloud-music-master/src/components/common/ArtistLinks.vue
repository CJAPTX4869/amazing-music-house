<script setup lang="ts">
import { computed } from 'vue';
import { useRouter } from 'vue-router';

const props = defineProps<{ item: any }>();
const router = useRouter();

const links = computed(() => {
  const raw = props.item?.artist || props.item?.ar?.map((a: any) => a?.name).filter(Boolean).join(' / ') || '';
  const names = raw.split(/[、,，/]/).map((name: string) => name.trim()).filter(Boolean);
  const ids = Array.isArray(props.item?.artistIds) ? props.item.artistIds : [];
  if (!names.length) return [{ name: '未知歌手', id: null }];
  return names.map((name: string, index: number) => ({ name, id: ids[index] ?? null }));
});

function openArtist(id: number) {
  if (id) router.push(`/artist/${id}`);
}
</script>

<template>
  <span class="artist-links">
    <template v-for="(link, index) in links" :key="link.id ?? link.name + '-' + index">
      <button v-if="link.id" type="button" class="artist-link" @click.stop="openArtist(link.id)">
        {{ link.name }}
      </button>
      <span v-else class="artist-text">{{ link.name }}</span>
      <span v-if="index < links.length - 1" class="artist-sep"> / </span>
    </template>
  </span>
</template>

<style scoped lang="scss">
.artist-links {
  display: inline;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.artist-link {
  display: inline;
  padding: 0;
  border: 0;
  background: transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
}
.artist-link:hover {
  color: var(--primary, #18a058);
  text-decoration: underline;
}
.artist-sep { opacity: .55; }
</style>
