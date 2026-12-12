<template>
  <el-dialog :model-value="modelValue" :title="title" width="min(640px, 95vw)" @update:model-value="$emit('update:modelValue', $event)">
    <div :aria-busy="loading">
      <p v-if="loading" role="status">关系加载中…</p>
      <p v-else-if="error" role="alert">{{ error }} <el-button @click="load(page)">重试</el-button></p>
      <p v-else-if="!users.length" class="empty">{{ activeKind === 'common' ? '暂无共同关注' : '暂无用户' }}</p>
      <div v-for="user in users" :key="user.id" class="relation-row"><SocialUserControls :user="user" @common="showCommon" /></div>
      <el-pagination v-if="total > 10" layout="prev, pager, next" :total="total" :page-size="10"
        :current-page="page" :disabled="loading" @current-change="load" />
    </div>
  </el-dialog>
</template>
<script setup lang="ts">
import { computed, ref, watch, onBeforeUnmount } from 'vue'
import { getSocialUsers, type SocialUser } from '@/api/community'
import { useSocialStore } from '@/stores/social'
import SocialUserControls from './SocialUserControls.vue'
const props = defineProps<{ modelValue: boolean; kind: 'following' | 'followers' | 'common'; target?: SocialUser | null }>()
defineEmits<{ 'update:modelValue': [value: boolean] }>()
const activeKind = ref(props.kind)
const activeTarget = ref(props.target)
const users = ref<SocialUser[]>([])
const page = ref(1)
const total = ref(0)
const loading = ref(false)
const error = ref('')
const social = useSocialStore()
let serial = 0
const title = computed(() => activeKind.value === 'common' ? `与 ${activeTarget.value?.nickname || '该用户'} 的共同关注`
  : activeKind.value === 'following' ? '我的关注' : '我的粉丝')
async function load(number = 1) {
  const request = ++serial
  loading.value = true; error.value = ''; users.value = []
  try {
    const result = await getSocialUsers(activeKind.value, number, activeTarget.value?.id)
    if (request !== serial) return
    if (result.code !== 0) throw new Error(result.msg)
    users.value = result.data.result; total.value = result.data.totalSize; page.value = number
    await social.load(users.value.map(user => user.id), true)
  } catch (failure) {
    if (request === serial) error.value = failure instanceof Error ? failure.message : '关系加载失败'
  } finally { if (request === serial) loading.value = false }
}
function showCommon(user: SocialUser) { activeKind.value = 'common'; activeTarget.value = user; load(1) }
watch([() => props.modelValue, () => props.kind, () => props.target?.id], () => {
  serial++
  if (props.modelValue) { activeKind.value = props.kind; activeTarget.value = props.target; load(1) }
})
watch(() => social.revision, () => { if (props.modelValue) load(1) })
onBeforeUnmount(() => { serial++ })
</script>
<style scoped>
.relation-row { padding: 14px 0; border-bottom: 1px solid var(--el-border-color-lighter); }
.empty { padding: 24px 0; text-align: center; color: var(--el-text-color-secondary); }
.el-pagination { justify-content: center; margin-top: 16px; }
</style>
