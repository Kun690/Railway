import axios from 'axios'
import { OpenAPI } from '@/api/core/OpenAPI'

export type ApiResult<T> = {
  success: boolean
  code: number
  msg: string
  data: T
}

export type BenefitActivity = {
  id: number
  activityName: string
  beginTime: string
  endTime: string
  totalStock: number
  displayStock: number
  quotaAmount: number
  activityStatus: 'NOT_STARTED' | 'IN_PROGRESS' | 'ENDED' | 'DISABLED'
}

export type BenefitClaim = {
  eventId: string
  status: 'PROCESSING' | 'SUCCESS' | 'FAILED'
}

export type BenefitClaimStatus = BenefitClaim & {
  activityId: number
  quotaAmount: number
  failReason: string | null
}

export type BenefitEntitlement = {
  sourceActivityId: number
  totalQuota: number
  usedQuota: number
  remainingQuota: number
  status: number
  expireTime: string | null
}

export type BenefitEntitlementSummary = {
  totalQuota: number
  usedQuota: number
  remainingQuota: number
  entitlements: BenefitEntitlement[]
}

const baseUrl = OpenAPI.BASE.replace(/\/$/, '')

export async function getBenefitActivity(activityId: number, endpoint = baseUrl + '/benefit') {
  const response = await axios.get<ApiResult<BenefitActivity>>(
    `${endpoint}/activities/${activityId}`
  )
  return response.data
}

export async function claimBenefit(activityId: number, endpoint = baseUrl + '/benefit') {
  const response = await axios.post<ApiResult<BenefitClaim>>(
    `${endpoint}/activities/${activityId}/claim`
  )
  return response.data
}

export async function getBenefitClaimStatus(eventId: string, endpoint = baseUrl + '/benefit') {
  const response = await axios.get<ApiResult<BenefitClaimStatus>>(
    `${endpoint}/claims/${encodeURIComponent(eventId)}`
  )
  return response.data
}

/** 尚未领取返回成功且 data=null，不需要提示错误。 */
export async function getBenefitClaimStatusByActivity(activityId: number, endpoint = baseUrl + '/benefit') {
  const response = await axios.get<ApiResult<BenefitClaimStatus | null>>(
    `${endpoint}/claims/activity/${activityId}`
  )
  return response.data
}

export async function getMyBenefitEntitlements(endpoint = baseUrl + '/benefit') {
  const response = await axios.get<ApiResult<BenefitEntitlementSummary>>(
    `${endpoint}/entitlements/me`
  )
  return response.data
}
