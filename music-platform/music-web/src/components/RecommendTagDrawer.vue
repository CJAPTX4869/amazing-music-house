<template>
  <el-drawer
    v-model="visible"
    direction="rtl"
    size="680px"
    :close-on-click-modal="false"
    class="recommend-tag-drawer"
  >
    <template #header>
      <div class="drawer-title">
        <b>推荐标签</b>
        <span v-if="songTitle" class="song-title">· {{ songTitle }}</span>
        <span v-if="loadedSources.length" class="source-hint">来源：{{ loadedSources.join(' / ') }}</span>
      </div>
    </template>

    <div v-loading="loading" class="tag-drawer-body">
      <div class="selected-summary">
        <span class="summary-count">已选 {{ selectedTags.length }} 个</span>
        <div class="selected-chips">
          <el-tag v-for="t in selectedTags" :key="t.dimension + ':' + t.tag" size="small" effect="plain">
            {{ t.tag }}
          </el-tag>
          <span v-if="!selectedTags.length" class="empty-tip">还没有选择推荐标签</span>
        </div>
      </div>

      <div class="section-card">
        <div class="section-title">
          系统属性
          <span class="hint">用于纯音乐判定与召回，不属于五类导航标签</span>
        </div>
        <div v-for="[dimKey, dim] in baseDims" :key="dimKey" class="dim-row">
          <span class="dim-label">
            {{ dim.label }}<b v-if="dim.required" class="required">*</b>
          </span>
          <div class="chips">
            <button
              v-for="value in dim.values"
              :key="value"
              type="button"
              class="tag-chip"
              :class="{ active: isActive(dimKey, value) }"
              @click="toggleTag(dimKey, value)"
            >{{ value }}</button>
          </div>
        </div>
      </div>

      <div v-for="section in navSections" :key="section.group" class="section-card">
        <div class="section-title">
          {{ section.group }}
          <span v-if="section.hasMulti" class="hint">
            多选 ≤{{ section.max }}
          </span>
        </div>
        <div v-for="[dimKey, dim] in section.dims" :key="dimKey" class="dim-row">
          <span class="dim-label">
            {{ dim.label }}<em v-if="dim.multi" class="count">{{ selectedCount(dimKey) }}/{{ dim.max }}</em>
          </span>
          <div class="chips">
            <button
              v-for="value in dim.values"
              :key="value"
              type="button"
              class="tag-chip"
              :class="{ active: isActive(dimKey, value), disabled: chipDisabled(dimKey) }"
              :disabled="chipDisabled(dimKey)"
              @click="toggleTag(dimKey, value)"
            >{{ value }}</button>
          </div>
        </div>

        <div v-if="section.group === '语种' && languageDim" class="language-detail">
          <span class="dim-label">具体语种（可选）</span>
          <el-select
            v-model="form.language"
            clearable
            filterable
            :disabled="form.vocal_type === '纯音乐' || !form.language_group"
            placeholder="先选语种分组；纯音乐不填语种"
            style="width: 260px"
          >
            <el-option v-for="v in languageDim.values" :key="v" :label="v" :value="v" />
          </el-select>
        </div>
      </div>

      <p class="footer-tip">
        推荐标签保存为人工校对（source=manual），会替换这首歌现有的推荐标签；选项来自共享词表 recommend-tag-vocab.json。
      </p>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading" @click="save">保存推荐标签</el-button>
    </template>
  </el-drawer>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { getRecommendTagVocab, getSongRecommendTags, saveSongRecommendTags } from '@/api/recommend'
import type { RecommendTagDimension, RecommendTagItem, RecommendTagVocab, SongTag } from '@/api/recommend'

const props = defineProps<{
  modelValue: boolean
  songId: number | null
  songTitle?: string
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'saved', rows: SongTag[]): void
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value),
})

const MULTI_DIMS = ['style', 'instrument', 'emotion', 'scene', 'theme'] as const
const emptyForm = () => ({
  vocal_type: '', language_group: '', language: '',
  style: [] as string[], instrument: [] as string[], emotion: [] as string[],
  scene: [] as string[], theme: [] as string[],
})
const form = reactive<Record<string, any>>(emptyForm())
const vocab = ref<RecommendTagVocab | null>(null)
const loading = ref(false)
const saving = ref(false)
const loadedSources = ref<string[]>([])

const baseDims = computed(() => {
  const dims = vocab.value?.dimensions
  if (!dims) return []
  return (['vocal_type', 'instrument'] as const)
    .filter(key => dims[key])
    .map(key => [key, dims[key]] as [string, RecommendTagDimension])
})

const languageDim = computed(() => vocab.value?.dimensions.language || null)

const navSections = computed(() => {
  const v = vocab.value
  if (!v) return []
  const groups = v.navigationGroups?.length ? v.navigationGroups : ['语种', '风格', '场景', '情感', '主题']
  return groups.map(group => {
    const dims = Object.entries(v.dimensions)
      .filter(([key, d]) => d.navigationGroup === group && key !== 'language')
    const first = dims[0]?.[1]
    return {
      group,
      dims,
      hasMulti: !!first?.multi,
      max: first?.max || 1,
    }
  })
})

const selectedTags = computed(() => {
  const dims = vocab.value?.dimensions || {}
  const out: { dimension: string; tag: string; label: string }[] = []
  for (const [dimension, def] of Object.entries(dims)) {
    const value = form[dimension]
    if (Array.isArray(value)) {
      for (const tag of value) out.push({ dimension, tag, label: def.label })
    } else if (value) {
      out.push({ dimension, tag: String(value), label: def.label })
    }
  }
  return out
})

function isActive(dimension: string, value: string) {
  const cur = form[dimension]
  return Array.isArray(cur) ? cur.includes(value) : cur === value
}

function chipDisabled(dimension: string) {
  return dimension === 'language_group' && form.vocal_type === '纯音乐'
}

function selectedCount(dimension: string) {
  const v = form[dimension]
  return Array.isArray(v) ? v.length : (v ? 1 : 0)
}

function toggleTag(dimension: string, value: string) {
  const def = vocab.value?.dimensions[dimension]
  if (!def) return
  if (def.multi) {
    const arr = form[dimension] as string[]
    const idx = arr.indexOf(value)
    if (idx >= 0) {
      arr.splice(idx, 1)
    } else if (arr.length >= def.max) {
      ElMessage.warning(`${def.label}最多选 ${def.max} 个`)
      return
    } else {
      arr.push(value)
    }
  } else {
    form[dimension] = form[dimension] === value ? '' : value
    if (dimension === 'language_group' && !form.language_group) form.language = ''
    if (dimension === 'vocal_type' && form.vocal_type === '纯音乐') {
      form.language_group = ''
      form.language = ''
    }
  }
}

function resetForm() {
  Object.assign(form, emptyForm())
  loadedSources.value = []
}

function applyRows(rows: SongTag[]) {
  resetForm()
  for (const row of rows || []) {
    if (!(row.dimension in form)) continue
    if (!loadedSources.value.includes(row.source || '')) {
      if (row.source) loadedSources.value.push(row.source)
    }
    if (MULTI_DIMS.includes(row.dimension as any)) {
      const arr = form[row.dimension] as string[]
      if (!arr.includes(row.tag)) arr.push(row.tag)
    } else if (!form[row.dimension]) {
      form[row.dimension] = row.tag
    }
  }
  // 兼容旧数据：有 language 但没有 language_group 时，让具体语种下拉仍可见
  if (form.language && !form.language_group) form.language_group = '其他/未知'
}

async function load() {
  if (!props.songId) return
  loading.value = true
  try {
    const [v, rows] = await Promise.all([
      getRecommendTagVocab(),
      getSongRecommendTags(props.songId),
    ])
    vocab.value = v
    applyRows(rows || [])
  } catch {
    // 拦截器已提示
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!props.songId || !vocab.value) return
  if (!form.vocal_type) {
    ElMessage.warning('请选择演唱类型')
    return
  }
  if (form.vocal_type === '纯音乐') {
    form.language_group = ''
    form.language = ''
  }
  const tags: RecommendTagItem[] = []
  for (const dimension of Object.keys(vocab.value.dimensions)) {
    const value = form[dimension]
    if (Array.isArray(value)) {
      for (const tag of value) tags.push({ dimension, tag })
    } else if (value) {
      tags.push({ dimension, tag: String(value) })
    }
  }
  saving.value = true
  try {
    const rows = await saveSongRecommendTags(props.songId, tags)
    emit('saved', rows || [])
    ElMessage.success('推荐标签已保存')
    visible.value = false
  } catch {
    // 拦截器已提示
  } finally {
    saving.value = false
  }
}

watch(
  () => [props.modelValue, props.songId] as const,
  ([open]) => {
    if (open && props.songId) void load()
  },
  { immediate: true }
)
</script>

<style scoped lang="scss">
.drawer-title {
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
  .song-title { color: #606266; font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .source-hint { margin-left: auto; color: #909399; font-size: 12px; white-space: nowrap; }
}
.tag-drawer-body { display: flex; flex-direction: column; gap: 14px; }
.selected-summary {
  padding: 10px 12px;
  background: #f5f7fa;
  border: 1px solid #e4e7ed;
  border-radius: 8px;
  .summary-count { font-size: 13px; color: #606266; font-weight: 600; }
  .selected-chips { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
  .empty-tip { color: #a8abb2; font-size: 12px; }
}
.section-card {
  padding: 12px 14px;
  border: 1px solid #ebeef5;
  border-radius: 8px;
  .section-title {
    font-weight: 600;
    color: #303133;
    margin-bottom: 8px;
    .hint { margin-left: 8px; font-size: 12px; color: #a8abb2; font-weight: 400; }
  }
}
.dim-row {
  display: flex;
  align-items: flex-start;
  padding: 8px 0;
  gap: 10px;
  &:not(:last-child) { border-bottom: 1px dashed #f0f2f5; }
}
.dim-label { flex: 0 0 76px; padding-top: 5px; font-size: 13px; color: #606266; }
.count { font-style: normal; margin-left: 4px; font-size: 11px; color: #a8abb2; }
.required { color: #f56c6c; margin-left: 2px; }
.chips { display: flex; flex-wrap: wrap; gap: 7px; flex: 1; min-width: 0; }
.tag-chip {
  border: 1px solid #dcdfe6;
  background: #fff;
  color: #606266;
  border-radius: 14px;
  padding: 5px 12px;
  font-size: 13px;
  line-height: 1.2;
  cursor: pointer;
  transition: all .12s ease;
  &:hover:not(:disabled) { color: #18a058; border-color: #7bcaa0; background: #f0faf5; }
  &.active { color: #fff; background: #18a058; border-color: #18a058; }
  &:disabled, &.disabled { cursor: not-allowed; opacity: .45; }
}
.language-detail {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-top: 10px;
  margin-top: 2px;
  border-top: 1px dashed #f0f2f5;
  .dim-label { padding-top: 0; }
}
.footer-tip { margin: 0; color: #909399; font-size: 12px; line-height: 1.6; }
</style>
