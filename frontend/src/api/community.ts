import { shallowRef } from 'vue'
import { railwayMode } from '@/railwayMode'
import { railBase, type RailScope } from './rail'
import axios from 'axios'
import { OpenAPI } from '@/api/core/OpenAPI'

type ApiResult<T> = { success: boolean; code: number; msg: string; data: T }
type PageResult<T> = { totalSize: number; pageSize: number; pageNumber: number; result: T[] }

export type SocialUser = { id: number; nickname: string | null; logo: string | null; following?: boolean }
export type FeedPost = {
  id: string; title: string; content: string; zanCnt: number; collectCnt: number; viewCnt: number
  resourceId?: number; activityId?: number; sectionId?: number; createTime?: string; author?: SocialUser | null
}
export const communityScope = shallowRef<RailScope>()
export function communityUrl() {
  if (!railwayMode) return baseUrl + '/community'
  const scope = communityScope.value
  if (!scope) throw new Error('请选择工作范围')
  return railBase + '/projects/' + scope.projectId + '/sections/' + scope.sectionId + '/community'
}
export async function casePage(pageNo: number, favorites: boolean) {
  const path = favorites ? '/post/collect-list' : '/post/index-list'
  return (await axios.get<ApiResult<PageResult<FeedPost>>>(communityUrl()+path,{params:{pageNo,pageSize:10}})).data
}
export async function hotCases(range: string) {
  return (await axios.get<ApiResult<PageResult<FeedPost>>>(communityUrl()+'/post/hot-list',{params:{range,limit:10}})).data
}
export async function publishCase(post: object) {
  return (await axios.post<ApiResult<void>>(communityUrl()+'/post/create-one',post)).data
}
export type FollowingFeed = { result: FeedPost[]; hasMore: boolean; nextCursor: string | null }
export async function getFollowingFeed(cursor?: string, limit = 10) {
  return (await axios.get<ApiResult<FollowingFeed>>(`${communityUrl()}/feed/following`, { params: { cursor, limit } })).data
}
export async function getFollowStatuses(ids: number[]) {
  return (await axios.post<ApiResult<Record<number, boolean>>>(`${communityUrl()}/follows/status`, ids)).data
}
export async function setFollowing(id: number, following: boolean) {
  const url = `${communityUrl()}/follows/${id}`
  return following ? (await axios.post<ApiResult<boolean>>(url)).data : (await axios.delete<ApiResult<boolean>>(url)).data
}
export async function getSocialUsers(kind: 'following' | 'followers' | 'common', pageNo = 1, targetId?: number) {
  const url = kind === 'common' ? `${communityUrl()}/follows/${targetId}/common` : `${communityUrl()}/follows`
  return (await axios.get<ApiResult<PageResult<SocialUser>>>(url, { params: { kind, pageNo, pageSize: 10 } })).data
}

export type PostInteraction = {
  postId: string
  liked: boolean
  collectId: number | null
  commentCount: number
}

export type CommunityComment = {
  id: number
  commentUser: { id: number; nickname: string | null; logo: string | null } | null
  isMyComment: boolean
  commentContent: string
  createTime: string
}

export type CommunityReply = {
  id: number
  commentId: number
  replyUser: CommunityComment['commentUser']
  repliedUser: CommunityComment['commentUser']
  repliedId: number | null
  isMyReply: boolean
  content: string
  createTime: string
}

const baseUrl = OpenAPI.BASE.replace(/\/$/, '')

// Passive analytics has its own client: failure must not toast repeatedly or redirect the reader.
const viewHttp = axios.create({ withCredentials: true, timeout: 5000 })
export type PostViewResult = {
  counted: boolean; viewCnt: number | null
  reason: 'COUNTED' | 'ALREADY_COUNTED' | 'SELF_VIEW' | 'RATE_LIMITED' | 'TEMPORARILY_UNAVAILABLE'
}
export async function getViewPolicy() {
  return (await viewHttp.get<ApiResult<number>>(`${communityUrl()}/post/view-policy`)).data
}
export async function reportPostView(postId: string, signal: AbortSignal) {
  return (await viewHttp.post<ApiResult<PostViewResult>>(
    `${communityUrl()}/post/${encodeURIComponent(postId)}/effective-view`, undefined, { signal }
  )).data
}

export async function getPostInteractions(postIds: string[]) {
  const response = await axios.post<ApiResult<PostInteraction[]>>(
    `${communityUrl()}/post/interaction-states`, postIds
  )
  return response.data
}

export async function likePost(postId: string) {
  const response = await axios.post<ApiResult<boolean>>(`${communityUrl()}/zan-one-post`, { postId })
  return response.data
}

export async function unlikePost(postId: string) {
  const response = await axios.post<ApiResult<boolean>>(`${communityUrl()}/un-zan-one-post`, { postId })
  return response.data
}

export async function collectPost(postId: string) {
  const response = await axios.post<ApiResult<number>>(`${communityUrl()}/collect-one-post`, { postId })
  return response.data
}

export async function uncollectPost(postId: string, collectId: number) {
  const response = await axios.post<ApiResult<boolean>>(
    `${communityUrl()}/un-collect-one-post/${collectId}`, { postId }
  )
  return response.data
}

export async function getPostComments(postId: string, pageNo = 1, pageSize = 10) {
  const response = await axios.get<ApiResult<PageResult<CommunityComment>>>(
    `${communityUrl()}/post/comment-list/${encodeURIComponent(postId)}`,
    { params: { pageNo, pageSize } }
  )
  return response.data
}

export async function addPostComment(postId: string, content: string) {
  const response = await axios.post<ApiResult<number>>(`${communityUrl()}/comment`, {
    postId, content, commentType: 'COMMENT'
  })
  return response.data
}

export async function deletePostComment(commentId: number) {
  const response = await axios.post<ApiResult<boolean>>(
    `${communityUrl()}/delete-comment/${commentId}`
  )
  return response.data
}

export async function getCommentReplies(commentId: number, pageNo = 1, pageSize = 5) {
  const response = await axios.get<ApiResult<PageResult<CommunityReply>>>(
    `${communityUrl()}/post/reply-list/${commentId}`, { params: { pageNo, pageSize } }
  )
  return response.data
}

export async function addCommentReply(commentId: number, content: string, replyId?: number) {
  const response = await axios.post<ApiResult<number>>(`${communityUrl()}/comment-reply`, {
    commentId, content, replyId, commentType: 'REPLY'
  })
  return response.data
}

export async function deleteCommentReply(replyId: number) {
  const response = await axios.post<ApiResult<boolean>>(`${communityUrl()}/delete-reply/${replyId}`)
  return response.data
}
