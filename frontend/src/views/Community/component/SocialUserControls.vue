<template>
  <div class="social-user">
    <RailAvatar v-if="railwayMode" :name="user.nickname" :logo="user.logo" />
    <el-avatar v-else :size="32" :src="resolveAvatar(user.logo)" aria-hidden="true">{{ (user.nickname || '用户').slice(0, 1) }}</el-avatar>
    <div class="social-name"><span>{{ user.nickname || `用户 ${user.id}` }}</span><small>用户 {{ user.id }}</small></div>
    <span v-if="isSelf" class="self-label">本人</span>
    <div v-else-if="userStore.userInfo.id" class="social-actions">
      <el-button v-if="social.failed[user.id]" @click="social.load([user.id], true)">重试关注状态</el-button>
      <el-button v-else :type="social.following[user.id] ? 'default' : 'primary'"
        :loading="!!social.busy[user.id]" :disabled="social.following[user.id] === undefined"
        :aria-label="`${social.following[user.id] ? '取消关注' : '关注'} ${user.nickname || `用户 ${user.id}`}`" @click="toggle">
        {{ social.following[user.id] ? '已关注' : '关注' }}
      </el-button>
      <el-button link type="primary" :aria-label="`查看与 ${user.nickname || `用户 ${user.id}`} 的共同关注`"
        @click="$emit('common', user)">共同关注</el-button>
    </div>
  </div>
</template>
<script setup lang="ts">
import RailAvatar from '@/components/Layout/RailAvatar.vue'
import { railwayMode } from '@/railwayMode'
import { computed, watch } from 'vue'
import type { SocialUser } from '@/api/community'
import { useUserStore } from '@/stores/user'
import { useSocialStore } from '@/stores/social'
import { resolveAvatar } from '@/utils/avatar'
const props = defineProps<{ user: SocialUser }>()
defineEmits<{ common: [user: SocialUser] }>()
const userStore = useUserStore()
const social = useSocialStore()
const isSelf = computed(() => props.user.id === userStore.userInfo.id)
watch([() => props.user.id, () => userStore.userInfo.id], () => social.load([props.user.id]), { immediate: true })
async function toggle() { try { await social.toggle(props.user.id) } catch { /* Shared interceptor reports errors. */ } }
</script>
<style scoped lang="scss">
.social-user { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.social-name { display: flex; flex-direction: column; flex: 1; min-width: 80px; overflow-wrap: anywhere; color: var(--el-text-color-primary); }
.social-name small, .self-label { color: var(--el-text-color-secondary); font-size: 12px; }
.social-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.social-actions :deep(.el-button + .el-button) { margin-left: 0; }
.social-actions :deep(.el-button) { min-height: 36px; }
@media (max-width: 600px) { .social-actions :deep(.el-button) { min-height: 44px; } }
</style>
