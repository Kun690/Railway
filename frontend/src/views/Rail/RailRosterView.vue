<template>
  <section class="roster">
    <header class="rail-heading" :class="{ 'roster-heading': !stockMode && !trainingMode && !area }">
      <h1>{{ stockMode ? '物资台账' : trainingMode ? '培训与办公配额' : area === 'community' ? '案例交流' : area === 'search' ? '项目搜索' : area === 'ai' ? '现场问答与昨日台账' : '现场人员名册' }}</h1>
      <div class="rail-context">
        <label v-if="scopes.length" class="rail-scope">
          <el-icon><Location /></el-icon>
          <select v-model="selected" aria-label="工作范围">
            <option v-for="scope in scopes" :key="key(scope)" :value="key(scope)">
              {{ scope.projectName }} · {{ scope.sectionName }}
            </option>
          </select>
          <el-icon><ArrowDown /></el-icon>
        </label>
        <span v-if="active" class="rail-position">
          <el-icon><User /></el-icon>{{ active.roles.split(',').map(role => roles[role]).join('、') }}
        </span>
      </div>
    </header>
    <el-alert v-if="message" :title="message" :closable="false" />
    <el-button v-if="!user.userInfo.id" @click="user.getUserData()">重查登录状态</el-button>
    <el-button v-else-if="failed" @click="attempt++">重新加载范围</el-button>
    <template v-if="active">
      <RailStock v-if="stockMode" :key="user.sessionRevision + '/' + selected" :scope="active" />
      <RailTraining v-else-if="trainingMode" :key="user.sessionRevision + '/' + selected" :scope="active" />
      <CommunityView v-else-if="area === 'community'" :scope="active" :key="'case/'+user.sessionRevision+'/'+selected" />
      <SearchView v-else-if="area === 'search'" :scope="active" :key="'search/'+user.sessionRevision+'/'+selected" />
      <SseView v-else-if="area === 'ai'" :scope="active" :scopes="scopes" :key="'ai/'+user.sessionRevision+'/'+selected" />
      <RailPeople v-else :key="user.sessionRevision + '/' + selected" :scope="active" />
    </template>
  </section>
</template>

<script setup lang="ts">
import { ArrowDown, Location, User } from '@element-plus/icons-vue'
import CommunityView from '../Community/CommunityView.vue'
import SearchView from '../Search/SearchView.vue'
import SseView from '../Sse/SseView.vue'
import { communityScope } from '@/api/community'
import { useRoute } from 'vue-router'
import { computed, ref, watch, onBeforeUnmount } from 'vue'
import { railGet, type RailScope } from '@/api/rail'
import { useUserStore } from '@/stores/user'
import RailPeople from './RailPeople.vue'
import RailStock from './RailStock.vue'

import RailTraining from './RailTraining.vue'

const props = defineProps<{ stockMode?: boolean, trainingMode?: boolean, area?: string }>()

const route = useRoute()
const user = useUserStore()
const scopes = ref<RailScope[]>([])
const selected = ref('')
const message = ref('')
const failed = ref(false)
const attempt = ref(0)
const key = (s: RailScope) => s.projectId + '/' + s.sectionId
const active = computed(() => scopes.value.find(s => key(s) === selected.value))
watch([active, () => props.area], ([scope, area]) => {
  communityScope.value = area === 'community' || area === 'search' ? scope : undefined
}, {flush:'sync'})
onBeforeUnmount(() => { communityScope.value = undefined })
watch(() => route.query.scope, value => {
  const requested = scopes.value.find(scope => key(scope) === value)
  if (requested) selected.value = key(requested)
})
const roles: Record<string, string> = {
  MATERIAL_CLERK: '物资经办人', SAFETY_DIRECTOR: '项目安全总监', SAFETY_OFFICER: '安监专务',
  TRAINING_ADMIN: '培训管理员', MEMBER: '普通成员'
}

const savedScopeKey = () => 'rail-training-scope/' + user.userInfo.id
watch(selected, value => {
  if (props.trainingMode && value && user.userInfo.id) sessionStorage.setItem(savedScopeKey(), value)
})

watch([() => user.userInfo.id, () => user.sessionRevision, attempt], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  selected.value = ''
  scopes.value = []
  failed.value = false
  message.value = '正在读取工作范围…'
  if (!user.userInfo.id) {
    message.value = '正在确认登录状态，连接恢复后可重查。'
    return
  }
  try {
    const result = await railGet<RailScope[]>('/scopes', controller.signal)
    if (controller.signal.aborted) return
    scopes.value = result
    const saved = route.query.scope || (props.trainingMode ? sessionStorage.getItem(savedScopeKey()) : null)
    const preferred = result.find(scope => key(scope) === saved) ?? result[0]
    selected.value = preferred ? key(preferred) : ''
    message.value = result.length ? '' : '此账号尚未获授项目岗位，请联系项目管理员。'
  } catch (error) {
    if (controller.signal.aborted) return
    failed.value = true
    message.value = error instanceof Error ? error.message : '工作范围读取失败'
  }
}, { immediate: true })
</script>


<style scoped lang="scss">
.roster {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 22px;
  min-width: 0;
  > .el-button { justify-self: start; }
}
.rail-heading, .rail-context, .rail-position { display: flex; align-items: center; flex-wrap: wrap; }
.rail-heading {
  justify-content: space-between;
  gap: 12px;
  h1 { font-size: 26px; font-weight: 700; letter-spacing: .5px; }
}
.rail-context { gap: 12px 18px; min-width: 0; }
.rail-position { gap: 7px; color: #355c65; font-size: 14px; }
.rail-position .el-icon { font-size: 17px; }
.rail-scope {
  max-width: 100%; position: relative; display: flex; align-items: center;
  .el-icon { color: var(--teal); font-size: 17px; position: absolute; left: 12px; pointer-events: none; }
  .el-icon:last-child { color: #52717b; left: auto; right: 12px; font-size: 13px; }
  select {
    font-weight: 550; cursor: pointer; appearance: none; padding: 0 35px 0 37px;
    background: #fff; height: 39px; max-width: min(100%,340px); text-overflow: ellipsis;
    border: 1px solid #d5e1e3; border-radius: 9px;
    box-shadow: 0 1px 3px #0a374a06;
    &:hover, &:focus-visible { border-color: var(--teal); }
  }
}
.roster-heading {
  position: relative; isolation: isolate; overflow: hidden;
  flex-direction: column; justify-content: center; align-items: start;
  padding: 26px 32px; min-height: 164px;
  background: #e6f4f0; border-radius: 16px;
  &::before {
    content: ''; position: absolute; inset: 0; z-index: -1;
    background: linear-gradient(90deg, #e6f4f0 0%,#e6f4f0 31%,#e6f4f000 66%),
      url('@/assets/rail-valley.svg') right 52% / 72% auto no-repeat;
  }
  h1 { font-size: 30px; letter-spacing: 1px; }
  .rail-context { max-width: 52%; }
  .rail-scope select { border-color: transparent; }
}
@media (max-width: 760px) {
  .roster { gap: 14px; }
  .rail-heading h1 { font-size: 23px; }
  .rail-context { gap: 9px; max-width: 100%; }
  .rail-scope select { max-width: 100%; }
  .rail-position { font-size: 13px; }
  .roster-heading {
    padding: 18px; min-height: 158px; gap: 18px;
    &::before { background: linear-gradient(90deg,#e6f4f0 0%,#e6f4f0c9 25%,#e6f4f022 84%),
      linear-gradient(0deg,#e6f4f0 0%,transparent 60%),url('@/assets/rail-valley.svg') right 53% / cover; }
    .rail-context { max-width: 100%; }
    .rail-scope select { padding-inline: 33px 28px; font-size: 13px; }
    .rail-position { background: #e6f4f0dc; padding: 4px 7px; border-radius: 6px; }
  }
}
</style>
