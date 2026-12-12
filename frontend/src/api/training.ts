import axios from 'axios'
import type { ApiResult } from './benefit'
import { railBase, type RailScope } from './rail'

export interface TrainingActivity {
  id: number
  activityName: string
  kind: 'PRACTICAL' | 'OFFICE' | 'DAILY'
  eligibleRole: string | null
  section: number
  status: number
  version: number
  beginTime: string
  endTime: string
}

export interface TrainingResource {
  id: number
  filename: string
  mediaType: string
  visibility: 'PROJECT' | 'PUBLIC'
}

export const kindNames = { PRACTICAL: '限额实训', OFFICE: '办公 AI 次数包', DAILY: '日常培训' }
export const roleNames: Record<string, string> = {
  MEMBER: '普通成员', TRAINING_ADMIN: '培训管理员', MATERIAL_CLERK: '物资经办人',
  SAFETY_DIRECTOR: '安全总监', SAFETY_OFFICER: '安监专务'
}
export function trainingUrl(scope: RailScope) {
  return railBase + '/projects/' + scope.projectId + '/sections/' + scope.sectionId + '/training'
}
export async function trainingGet<T>(url: string, signal?: AbortSignal) {
  const { data } = await axios.get<ApiResult<T>>(url, { signal })
  if (data.code !== 0) throw new Error(data.msg)
  return data.data
}
export async function trainingPost<T>(url: string, body: unknown) {
  const { data } = await axios.post<ApiResult<T>>(url, body)
  if (data.code !== 0) throw new Error(data.msg)
  return data.data
}
