import axios from 'axios'
import { OpenAPI } from '@/api/core/OpenAPI'
import type { ApiResult } from '@/api/benefit'

export interface RailScope {
  projectId: number
  sectionId: number
  projectName: string
  sectionName: string
  roles: string
}

export interface Person {
  id: number
  personNo: string
  personType: 'MANAGEMENT' | 'LABOUR'
  name: string
  contact?: string
  positionName?: string
  education?: string
  speciality?: string
  experienceYears?: number
  team?: string
  tradeName?: string
  specialOperation?: string
  certificate?: string
  entryDate?: string
  exitDate?: string
  hasCredentialFile: boolean
}

export interface PeoplePage {
  result: Person[]
  totalSize: number
}

export function peoplePath(scope: RailScope) {
  return '/projects/' + scope.projectId + '/sections/' + scope.sectionId + '/people'
}

export const railBase = OpenAPI.BASE + '/rail'

export async function railGet<T>(path: string, signal: AbortSignal): Promise<T> {
  const { data } = await axios.get<ApiResult<T>>(railBase + path, { signal })
  if (data.code !== 0) throw new Error(data.msg)
  return data.data
}
