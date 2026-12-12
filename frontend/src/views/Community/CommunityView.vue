<template>
    <section class="ai-bank-community-page">
        <div class="community-main-content">
            <CommunityPublisher :scope="scope" @submit="refresh" />
            <div class="community-toolbar">
                <el-radio-group v-model="mode" aria-label="社区信息流类型">
                    <el-radio-button value="all" label="all">{{ scope ? '全部案例' : '全部帖子' }}</el-radio-button>
                    <el-radio-button v-if="scope" value="favorites" label="favorites">我的收藏</el-radio-button>
                    <el-radio-button value="following" label="following">关注动态</el-radio-button>
                </el-radio-group>
                <div>
                    <el-button @click="openRelations('following')">我的关注</el-button>
                    <el-button @click="openRelations('followers')">我的粉丝</el-button>
                    <el-button :disabled="loading" @click="refresh">刷新列表</el-button>
                </div>
            </div>
            <p v-if="mode === 'following'" class="feed-hint">按发布时间倒序显示关注用户的帖子；新动态请刷新查看。</p>
            <FeedList :feed-list="feedList" :reading-paused="relationsVisible" />
            <div class="feed-status" :aria-busy="loading">
                <p v-if="error" role="alert">{{ error }}</p>
                <p v-else-if="!loading && !feedList.length" role="status">
                    {{ mode === 'following' ? '暂无关注动态，可以先在全部帖子中关注作者。' : '暂无帖子' }}
                </p>
                <el-button v-if="error" @click="error.includes('游标') || error.includes('关注关系') ? refresh() : loadMore()">重试</el-button>
                <el-button v-else-if="hasMore" :loading="loading" @click="loadMore">{{ loading ? '加载中' : '加载更多' }}</el-button>
                <p v-else-if="feedList.length" role="status">已经到底了</p>
            </div>
            <div ref="sentinel" class="feed-sentinel" aria-hidden="true" />
            <SocialRelations v-model="relationsVisible" :kind="relationKind" />
        </div>
        <HotCommunity />
    </section>
</template>
<script setup lang="ts">
import { ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import HotCommunity from './component/HotCommunity.vue'
import FeedList from './component/FeedList.vue'
import CommunityPublisher from './component/CommunityPublisher.vue'
import SocialRelations from './component/SocialRelations.vue'
import { Service } from '@/api/services/Service'
import type { RailScope } from '@/api/rail'
import { casePage, getFollowingFeed, type FeedPost } from '@/api/community'
import { useSocialStore } from '@/stores/social'
import { useUserStore } from '@/stores/user'
const props = defineProps<{ scope?: RailScope }>()
const mode = ref<'all' | 'following' | 'favorites'>('all')
const feedList = ref<FeedPost[]>([])
const pageNo = ref(1)
const cursor = ref<string | undefined>()
const loading = ref(false)
const hasMore = ref(true)
const error = ref('')
const sentinel = ref<HTMLElement | null>(null)
const relationsVisible = ref(false)
const relationKind = ref<'following' | 'followers'>('following')
const social = useSocialStore()
const user = useUserStore()
let serial = 0
let observer: IntersectionObserver | undefined
let disposed = false
function openRelations(kind: 'following' | 'followers') { relationKind.value = kind; relationsVisible.value = true }
async function loadMore() {
    if (loading.value || !hasMore.value || disposed) return
    const request = ++serial
    loading.value = true; error.value = ''
    try {
        let posts: FeedPost[]
        let more: boolean
        if (mode.value === 'following') {
            const result = await getFollowingFeed(cursor.value)
            if (request !== serial) return
            if (result.code !== 0) throw new Error(result.msg)
            posts = result.data.result; more = result.data.hasMore
            if (more && (!result.data.nextCursor || result.data.nextCursor === cursor.value)) throw new Error('信息流游标未推进，请刷新列表')
            cursor.value = result.data.nextCursor || undefined
        } else {
            const result = props.scope ? await casePage(pageNo.value,mode.value === 'favorites') : await Service.indexListUsingGet(pageNo.value, 10)
            if (request !== serial) return
            if (result.code !== 0) throw new Error(result.msg)
            posts = (result.data?.result || []) as FeedPost[]
            more = pageNo.value * 10 < (result.data?.totalSize || 0)
            pageNo.value++
        }
        const seen = new Set(feedList.value.map(post => post.id))
        feedList.value.push(...posts.filter(post => !seen.has(post.id)))
        hasMore.value = more
    } catch (failure) {
        if (request === serial) error.value = failure instanceof Error ? failure.message : '列表加载失败，请重试'
    } finally {
        if (request === serial) {
            loading.value = false
            await nextTick()
            if (!disposed && observer && sentinel.value) { observer.unobserve(sentinel.value); observer.observe(sentinel.value) }
        }
    }
}
function refresh() {
    serial++; loading.value = false; pageNo.value = 1; cursor.value = undefined
    feedList.value = []; hasMore.value = true; error.value = ''; loadMore()
}
watch(mode, refresh)
watch(() => social.revision, () => { if (mode.value === 'following') refresh() })
watch(() => user.userInfo.id, () => { relationsVisible.value = false; refresh() })
onMounted(() => {
    observer = new IntersectionObserver(entries => {
        if (entries.some(entry => entry.isIntersecting) && !error.value) loadMore()
    }, { rootMargin: '160px' })
    if (sentinel.value) observer.observe(sentinel.value)
    refresh()
})
onBeforeUnmount(() => { disposed = true; serial++; observer?.disconnect() })
</script>
<style lang="scss" scoped>
.ai-bank-community-page {
    width: min(1200px, calc(100% - 32px));
    margin: 0 auto;
    display: flex;
    .community-main-content {
        flex: 1;
        min-width: 0;
    }
    :deep(.el-card__body) {
        padding: 16px;
    }
}

.community-toolbar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 12px; margin-top: 16px; }
.community-toolbar > div:last-child { display: flex; gap: 8px; flex-wrap: wrap; }
.community-toolbar :deep(.el-button + .el-button) { margin-left: 0; }
.feed-hint { color: var(--el-text-color-secondary); font-size: 14px; }
.feed-status { text-align: center; padding: 20px 8px; color: var(--el-text-color-secondary); }
.feed-status [role='alert'] { color: var(--el-color-danger); }
.feed-sentinel { height: 1px; }
@media (max-width: 600px) { .community-toolbar :deep(.el-button) { min-height: 44px; } }

@media (max-width: 900px) {
    .ai-bank-community-page {
        flex-direction: column;
    }
}
</style>
