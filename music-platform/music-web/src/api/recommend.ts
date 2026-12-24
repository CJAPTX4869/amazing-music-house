import request from './request'

export interface RecommendTagDimension {
  label: string
  required: boolean
  multi: boolean
  max: number
  values: string[]
  descriptions?: Record<string, string>
  navigationGroup?: string | null
}

export interface RecommendTagVocab {
  version: number
  navigationGroups?: string[]
  dimensions: Record<string, RecommendTagDimension>
}

export interface SongTag {
  id?: number
  songId?: number
  dimension: string
  tag: string
  weight?: number
  source?: 'rule' | 'llm' | 'manual' | string
  model?: string | null
}

export interface RecommendTagItem {
  dimension: string
  tag: string
}

export interface RecommendStatus {
  totalSongs: number
  taggedSongs: number
  pendingTagSongs: number
  manualSongs: number
  llmSongs: number
  embeddingSongs: number
  missingEmbeddingSongs: number
  pendingTagIds: number[]
  missingEmbeddingIds: number[]
  pendingTagList: Array<{ id: number; title: string; artist?: string; status?: number }>
  missingEmbeddingList: Array<{ id: number; title: string; artist?: string; status?: number }>
}

export function getRecommendTagVocab() {
  return request.get<never, RecommendTagVocab>('/admin/recommend/tag-vocab')
}

export function getSongRecommendTags(songId: number) {
  return request.get<never, SongTag[]>(`/admin/recommend/songs/${songId}/tags`)
}

export function saveSongRecommendTags(songId: number, tags: RecommendTagItem[]) {
  return request.put<never, SongTag[]>(`/admin/recommend/songs/${songId}/tags`, { tags })
}

export function getRecommendStatus() {
  return request.get<never, RecommendStatus>('/admin/recommend/status')
}
