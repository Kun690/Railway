<template>
    <div class="community-feed-list">
        <div v-if="stateLoadFailed" class="state-error">
            互动状态加载失败 <el-button link type="primary" @click="loadStates">重试</el-button>
        </div>
        <div v-if="viewUnavailable" class="view-notice" role="status">
            浏览统计暂不可用，不影响阅读 <el-button link type="primary" @click="retryViews">重新统计</el-button>
        </div>
        <div v-for="feedItem in props.feedList" :key="feedItem.id" class="feed-item">
            <div v-if="feedItem.author" class="feed-author">
                <SocialUserControls :user="feedItem.author" @common="openCommon" />
                <small v-if="feedItem.createTime">{{ formatTime(feedItem.createTime) }}</small>
            </div>
            <div class="feed-title">{{ feedItem.title }}</div>
            <div class="feed-content">{{ feedItem.content }}<span v-view-exposure="{ postId: feedItem.id, authorId: feedItem.author?.id }" class="view-probe" aria-hidden="true" /></div>
            <a v-if="feedItem.resourceId" :href="communityUrl()+'/post/'+feedItem.id+'/attachment'" target="_blank" rel="noopener">查看案例附件</a>
            <small v-if="feedItem.activityId">关联培训 #{{ feedItem.activityId }}</small>
            <div class="feed-action">
                <div class="action-btns">
                    <button
                        type="button" class="btn-item" :class="{ active: !!states[feedItem.id]?.collectId }"
                        :disabled="statesLoading || stateLoadFailed || busy[feedItem.id]"
                        :aria-label="states[feedItem.id]?.collectId ? '取消收藏' : '收藏'"
                        @click="toggleCollect(feedItem)"
                    >
                        <el-icon><Star /></el-icon>
                        <span class="btn-text">{{ counts[feedItem.id]?.collect ?? feedItem.collectCnt ?? 0 }}</span>
                    </button>
                    <button
                        type="button" class="btn-item" :class="{ active: !!states[feedItem.id]?.liked }"
                        :disabled="statesLoading || stateLoadFailed || busy[feedItem.id]"
                        :aria-label="states[feedItem.id]?.liked ? '取消点赞' : '点赞'"
                        @click="toggleLike(feedItem)"
                    >
                        <el-icon><IconLike /></el-icon>
                        <span class="btn-text">{{ counts[feedItem.id]?.like ?? feedItem.zanCnt ?? 0 }}</span>
                    </button>
                    <button
                        type="button" class="btn-item" :disabled="statesLoading || stateLoadFailed"
                        aria-label="查看评论" @click="openComments(feedItem)"
                    >
                        <el-icon><ChatDotRound /></el-icon>
                        <span class="btn-text">{{ states[feedItem.id]?.commentCount ?? '—' }}</span>
                    </button>
                </div>
                <div class="browse-data" role="img" :aria-label="`累计浏览 ${Math.max(viewCounts[feedItem.id] ?? 0, feedItem.viewCnt ?? 0)} 次，包含历史记录`" title="累计有效浏览：登录用户停留后上报，同一用户同一帖子每天最多计一次，作者自览不计数；含历史累计值">
                    <el-icon><View /></el-icon>
                    <span class="browse-txt">{{ Math.max(viewCounts[feedItem.id] ?? 0, feedItem.viewCnt ?? 0) }}</span>
                </div>
            </div>
        </div>
    </div>

    <SocialRelations v-model="commonVisible" kind="common" :target="commonTarget" />
    <el-dialog v-model="commentDialogVisible" :title="`评论 · ${selectedPost?.title || ''}`" width="min(680px, 95vw)">
        <div v-if="commentsLoading" class="comment-status">评论加载中…</div>
        <div v-else-if="!comments.length" class="comment-status">暂无评论</div>
        <div v-else class="comment-list">
            <div v-for="comment in comments" :key="comment.id" class="comment-item">
                <div class="comment-meta">
                    <span>{{ comment.commentUser?.nickname || '用户' }}</span>
                    <span>{{ formatTime(comment.createTime) }}</span>
                    <el-button v-if="comment.isMyComment" link type="danger" @click="removeComment(comment.id)">删除</el-button>
                </div>
                <div class="comment-content">{{ comment.commentContent }}</div>
                <CommentReplies :comment="comment" />
            </div>
        </div>
        <el-pagination
            v-if="commentTotal > commentPageSize" class="comment-pagination"
            layout="prev, pager, next" :total="commentTotal" :page-size="commentPageSize"
            :current-page="commentPage" @current-change="loadComments"
        />
        <el-input v-model="commentDraft" type="textarea" :rows="3" :maxlength="500" show-word-limit placeholder="写下评论" />
        <template #footer>
            <el-button @click="commentDialogVisible = false">关闭</el-button>
            <el-button type="primary" :loading="commentSubmitting" @click="submitComment">发表评论</el-button>
        </template>
    </el-dialog>
</template>

<script setup lang="ts">
import { ref, watch, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import IconLike from './IconLike.vue'
import CommentReplies from './CommentReplies.vue'
import SocialUserControls from './SocialUserControls.vue'
import SocialRelations from './SocialRelations.vue'
import { communityUrl } from '@/api/community'
import { useSocialStore } from '@/stores/social'
import { usePostViews } from '@/composables/usePostViews'
import {
    addPostComment, collectPost, deletePostComment, getPostComments, getPostInteractions,
    likePost, uncollectPost, unlikePost,
    type CommunityComment, type PostInteraction, type FeedPost, type SocialUser
} from '@/api/community'

const props = defineProps<{ feedList: FeedPost[]; readingPaused?: boolean }>()
const userStore = useUserStore()
const social = useSocialStore()
const commonVisible = ref(false)
const commonTarget = ref<SocialUser | null>(null)
function openCommon(user: SocialUser) { commonTarget.value = user; commonVisible.value = true }
const states = ref<Record<string, PostInteraction>>({})
const counts = ref<Record<string, { like: number; collect: number }>>({})
const busy = ref<Record<string, boolean>>({})
const statesLoading = ref(false)
const stateLoadFailed = ref(false)
let stateRequestSerial = 0

const commentDialogVisible = ref(false)
const selectedPost = ref<FeedPost | null>(null)
const comments = ref<CommunityComment[]>([])
const commentsLoading = ref(false)
const commentTotal = ref(0)
const commentPage = ref(1)
const commentPageSize = 10
const commentDraft = ref('')
const commentSubmitting = ref(false)
const { directive: vViewExposure, counts: viewCounts, unavailable: viewUnavailable, retry: retryViews } = usePostViews(
    () => userStore.userInfo.id,
    () => !!props.readingPaused || commentDialogVisible.value || commonVisible.value
)

async function loadStates() {
    const serial = ++stateRequestSerial
    const posts = props.feedList
    counts.value = Object.fromEntries(posts.map(post => [post.id, {
        like: counts.value[post.id]?.like ?? post.zanCnt ?? 0, collect: counts.value[post.id]?.collect ?? post.collectCnt ?? 0
    }]))
    states.value = {}
    stateLoadFailed.value = false
    if (!posts.length) { statesLoading.value = false; return }
    social.load(posts.flatMap(post => post.author ? [post.author.id] : []))
    statesLoading.value = true
    try {
        const results: PostInteraction[] = []
        for (let start = 0; start < posts.length; start += 50) {
            const result = await getPostInteractions(posts.slice(start, start + 50).map(post => post.id))
            if (serial !== stateRequestSerial) return
            if (result.code !== 0) throw new Error(result.msg)
            results.push(...result.data)
        }
        if (serial !== stateRequestSerial) return
        states.value = Object.fromEntries(results.map(state => [state.postId, state]))
    } catch {
        if (serial === stateRequestSerial) stateLoadFailed.value = true
    } finally {
        if (serial === stateRequestSerial) statesLoading.value = false
    }
}

watch(
    [() => props.feedList.map(post => `${post.id}:${post.zanCnt}:${post.collectCnt}`).join(','), () => userStore.userInfo.id],
    loadStates,
    { immediate: true }
)

async function toggleLike(post: FeedPost) {
    const state = states.value[post.id]
    if (!state || busy.value[post.id]) return
    busy.value[post.id] = true
    try {
        const result = state.liked ? await unlikePost(post.id) : await likePost(post.id)
        if (result.code !== 0) return
        const liked = !state.liked
        states.value[post.id] = { ...state, liked }
        counts.value[post.id].like = Math.max(0, counts.value[post.id].like + (liked ? 1 : -1))
        ElMessage.success(liked ? '点赞成功' : '已取消点赞')
    } catch {
        // The shared HTTP interceptor already shows the request error.
    } finally {
        busy.value[post.id] = false
    }
}

async function toggleCollect(post: FeedPost) {
    const state = states.value[post.id]
    if (!state || busy.value[post.id]) return
    busy.value[post.id] = true
    try {
        const wasCollected = state.collectId !== null
        const result = wasCollected
            ? await uncollectPost(post.id, state.collectId!)
            : await collectPost(post.id)
        if (result.code !== 0) return
        states.value[post.id] = { ...state, collectId: wasCollected ? null : Number(result.data) }
        counts.value[post.id].collect = Math.max(0, counts.value[post.id].collect + (wasCollected ? -1 : 1))
        ElMessage.success(wasCollected ? '已取消收藏' : '收藏成功')
    } catch {
        // The shared HTTP interceptor already shows the request error.
    } finally {
        busy.value[post.id] = false
    }
}

function openComments(post: FeedPost) {
    selectedPost.value = post
    commentDraft.value = ''
    commentPage.value = 1
    commentDialogVisible.value = true
    loadComments(1)
}

async function loadComments(page: number) {
    const postId = selectedPost.value?.id
    if (!postId) return
    commentsLoading.value = true
    try {
        const result = await getPostComments(postId, page, commentPageSize)
        if (selectedPost.value?.id !== postId || result.code !== 0) return
        comments.value = result.data.result || []
        commentTotal.value = result.data.totalSize || 0
        commentPage.value = page
        const state = states.value[postId]
        if (state) states.value[postId] = { ...state, commentCount: commentTotal.value }
    } catch {
        if (selectedPost.value?.id === postId) comments.value = []
    } finally {
        if (selectedPost.value?.id === postId) commentsLoading.value = false
    }
}

async function submitComment() {
    const postId = selectedPost.value?.id
    const content = commentDraft.value.trim()
    if (!postId) return
    if (!content) {
        ElMessage.warning('评论内容不能为空')
        return
    }
    if (commentSubmitting.value) return
    commentSubmitting.value = true
    try {
        const result = await addPostComment(postId, content)
        if (result.code !== 0) return
        commentDraft.value = ''
        await loadComments(1)
        ElMessage.success('评论成功')
    } catch {
        // The shared HTTP interceptor already shows the request error.
    } finally {
        commentSubmitting.value = false
    }
}

async function removeComment(commentId: number) {
    try {
        const result = await deletePostComment(commentId)
        if (result.code !== 0) return
        const nextPage = comments.value.length === 1 && commentPage.value > 1
            ? commentPage.value - 1 : commentPage.value
        await loadComments(nextPage)
        ElMessage.success('评论已删除')
    } catch {
        // The shared HTTP interceptor already shows the request error.
    }
}

function formatTime(value: string) {
    return value ? new Date(value).toLocaleString('zh-CN') : ''
}
onBeforeUnmount(() => { stateRequestSerial++ })
</script>
<style lang="scss" scoped>
.community-feed-list {
    background-color: #fff;
    border-radius: 4px;
    margin-top: 12px;
    .state-error { padding: 12px 16px; color: var(--el-color-danger); }
    .feed-item {
        padding: 16px;
        .feed-author { margin-bottom: 12px; }
        .feed-author > small { display: block; margin-top: 6px; color: var(--el-text-color-secondary); }
        border-bottom: 1px solid var(--el-border-color-lighter);
        .feed-title {
            font-size: 18px;
            font-weight: 600;
            margin-bottom: 4px;
            color: #333;
        }
        .feed-content {
            position: relative;
            .view-probe { position: absolute; top: 0; left: 0; width: 100%; height: 100%; max-height: 200px; pointer-events: none; }
            font-size: 14px;
            color: #2f3338;
            margin-bottom: 8px;
            white-space: pre-wrap;
        }
        .feed-action {
            display: flex;
            justify-content: space-between;
            align-items: center;
            .action-btns {
                display: flex;
                gap: 16px;
                .btn-item {
                    color: #777;
                    display: inline-flex;
                    align-items: center;
                    gap: 4px;
                    border: 0;
                    padding: 4px 6px;
                    background: transparent;
                    cursor: pointer;
                    font: inherit;
                    &:hover, &.active { color: var(--el-color-primary); }
                    &:disabled { opacity: .55; cursor: not-allowed; }
                    &:focus-visible { outline: 2px solid var(--el-color-primary); outline-offset: 2px; }
                }
            }
            .browse-data {
                display: flex;
                align-items: center;
                gap: 4px;
                color: #999;
            }
        }
    }
}
.comment-status { padding: 20px; text-align: center; color: #999; }
.view-notice { padding: 12px 16px; color: var(--el-text-color-regular); font-size: 14px; }
.comment-list { max-height: min(50vh, 500px); overflow-y: auto; }
.comment-item { padding: 10px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.comment-meta { display: flex; align-items: center; gap: 12px; color: #888; font-size: 12px; }
.comment-content { margin-top: 6px; white-space: pre-wrap; word-break: break-word; }
.comment-pagination { margin: 12px 0; justify-content: center; }
</style>
