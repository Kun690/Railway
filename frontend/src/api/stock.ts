import axios from 'axios'
import type { ApiResult } from './benefit'
import { railBase } from './rail'

export interface Stock {
  id: number
  sectionId: number
  specId: number
  specName: string
  depotName: string
  unit: string
  quantity: string
  writable: boolean
  transferable: boolean
}
export const kinds = { RECEIPT: '到货入库', ISSUE: '现场领用', TRANSFER: '跨库调拨', OPENING: '期初入库' }
export const sources = { PURCHASE: '采购到货', RETURN: '退料归库', SITE: '现场领用', HANDOVER: '现场交接', OPENING: '期初盘点' }
export interface Command {
  token: string
  kind: Exclude<keyof typeof kinds, 'OPENING'>
  source: Exclude<keyof typeof sources, 'OPENING'>
  specId: number
  fromId: number | null
  toId: number | null
  quantity: string
  documentLine: string
}
export interface Movement {
  requestNo: string
  kind: keyof typeof kinds
  source: keyof typeof sources
  specName: string
  unit: string
  fromName?: string
  toName?: string
  quantity: string
  documentLine: string
  actorName: string
  businessTime: string
}
export interface Point { label: string; received: string; issued: string; balance: string; transfers: number }
export interface Board { refreshedAt: string; unit: string; all: Point; days: Point[]; months: Point[] }
export function postRail<T>(path: string, body?: Command) {
  return axios.post<ApiResult<T>>(railBase + path, body).then(r => r.data)
}
