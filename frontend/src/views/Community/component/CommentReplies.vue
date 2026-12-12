<template>
  <div class="comment-replies">
    <div class="reply-actions">
      <el-button link type="primary" @click="toggleReplies">{{ expanded ? '收起回复' : '查看回复' }}</el-button>
      <el-button link type="primary" :disabled="submitting" @click="startReply()">回复评论</el-button>
    </div>
    <div v-if="expanded" class="reply-thread">
      <div v-if="composing" class="reply-form">
        <label :for="`reply-draft-${comment.id}`">回复 {{ targetName }}</label>
        <el-input :id="`reply-draft-${comment.id}`" v-model="draft" type="textarea" :rows="2"
          :maxlength="500" show-word-limit :disabled="submitting" />
        <div class="reply-actions">
          <el-button :disabled="submitting" @click="composing = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="submitReply">发表回复</el-button>
        </div>
      </div>
      <div v-if="loading" role="status">回复加载中…</div>
      <div v-else-if="loadFailed" role="alert">
        回复加载失败 <el-button link type="primary" @click="loadReplies(page)">重试</el-button>
      </div>
      <div v-else-if="!replies.length" class="empty-replies">暂无回复</div>
      <div v-for="reply in replies" v-else :key="reply.id" class="reply-item">
        <div class="reply-meta">
          <span>{{ reply.replyUser?.nickname || '用户' }} 回复 {{ reply.repliedUser?.nickname || '用户' }}</span>
          <span>{{ formatTime(reply.createTime) }}</span>
        </div>
        <div class="reply-content">{{ reply.content }}</div>
        <el-button link type="primary" :disabled="submitting" @click="startReply(reply)">回复</el-button>
        <el-button v-if="reply.isMyReply" link type="danger" :loading="deleting === reply.id"
          :disabled="deleting !== null" @click="removeReply(reply.id)">删除</el-button>
      </div>
      <el-pagination v-if="total > pageSize" layout="prev, pager, next" :total="total"
        :page-size="pageSize" :current-page="page" @current-change="loadReplies" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, ref, onUnmounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  addCommentReply, deleteCommentReply, getCommentReplies,
  type CommunityComment, type CommunityReply
} from '@/api/community'

const props = defineProps<{ comment: CommunityComment }>()
const expanded = ref(false)
const loading = ref(false)
const loadFailed = ref(false)
const replies = ref<CommunityReply[]>([])
const page = ref(1)
const pageSize = 5
const total = ref(0)
const composing = ref(false)
const target = ref<CommunityReply | null>(null)
const targetName = computed(() => target.value?.replyUser?.nickname || props.comment.commentUser?.nickname || '用户')
const draft = ref('')
const submitting = ref(false)
const deleting = ref<number | null>(null)
let requestSerial = 0
onUnmounted(() => { requestSerial++ })

function toggleReplies() {
  expanded.value = !expanded.value
  if (expanded.value) loadReplies(1)
}

function startReply(reply?: CommunityReply) {
  target.value = reply || null
  draft.value = ''
  composing.value = true
  if (!expanded.value) {
    expanded.value = true
    loadReplies(1)
  }
  nextTick(() => document.getElementById(`reply-draft-${props.comment.id}`)?.scrollIntoView({ block: 'nearest' }))
}

async function loadReplies(nextPage: number) {
  const serial = ++requestSerial
  loading.value = true
  loadFailed.value = false
  try {
    const result = await getCommentReplies(props.comment.id, nextPage, pageSize)
    if (serial !== requestSerial) return
    if (result.code !== 0) throw new Error(result.msg)
    replies.value = result.data.result || []
    total.value = result.data.totalSize || 0
    page.value = nextPage
  } catch {
    if (serial === requestSerial) loadFailed.value = true
  } finally {
    if (serial === requestSerial) loading.value = false
  }
}

async function submitReply() {
  const content = draft.value.trim()
  if (!content) { ElMessage.warning('回复内容不能为空'); return }
  if (submitting.value) return
  submitting.value = true
  try {
    const result = await addCommentReply(props.comment.id, content, target.value?.id)
    if (result.code !== 0) return
    composing.value = false
    draft.value = ''
    await loadReplies(1)
    ElMessage.success('回复成功')
  } catch {
    // Request errors are displayed by the shared interceptor; retain the draft for retry.
  } finally {
    submitting.value = false
  }
}

async function removeReply(replyId: number) {
  if (deleting.value !== null) return
  deleting.value = replyId
  try {
    const result = await deleteCommentReply(replyId)
    if (result.code !== 0) return
    if (target.value?.id === replyId) { composing.value = false; target.value = null }
    await loadReplies(replies.value.length === 1 && page.value > 1 ? page.value - 1 : page.value)
    ElMessage.success('回复已删除')
  } catch {
    // The shared interceptor displays request errors.
  } finally {
    deleting.value = null
  }
}

function formatTime(value: string) { return value ? new Date(value).toLocaleString('zh-CN') : '' }
</script>

<style scoped>
.reply-actions { display: flex; gap: 12px; margin-top: 8px; }
.reply-thread { margin-top: 8px; padding: 12px; background: var(--el-fill-color-light); border-radius: 4px; }
.reply-item { padding: 8px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.reply-meta { display: flex; flex-wrap: wrap; gap: 8px; font-size: 12px; color: var(--el-text-color-secondary); }
.reply-content { margin: 6px 0; white-space: pre-wrap; overflow-wrap: anywhere; }
.reply-form { margin: 0 0 12px; }
.reply-form label { display: block; margin-bottom: 8px; }
.empty-replies { color: var(--el-text-color-secondary); }
</style>
