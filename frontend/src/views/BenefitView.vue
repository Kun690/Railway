<template>
  <section class="benefit-page">
    <header v-if="!endpoint" class="page-header">
      <h1>AI 权益</h1>
      <p>查看限量活动、领取权益并跟踪发放结果。</p>
    </header>

    <div class="benefit-grid">
      <el-card shadow="never" class="activity-card">
        <template #header>
          <div class="card-header">
            <span>{{ endpoint ? (practical ? '实训报名' : '次数包申请') : '权益活动' }}</span>
            <div v-if="!endpoint" class="activity-search">
              <el-input
                v-model="activityIdInput"
                label="活动 ID"
                placeholder="活动 ID"
                inputmode="numeric"
                @keydown.enter="loadActivity"
              />
              <el-button :loading="activityLoading" @click="loadActivity">查询</el-button>
            </div>
          </div>
        </template>

        <div v-if="activity" class="activity-details">
          <div class="activity-title-row">
            <h2>{{ activity.activityName }}</h2>
            <el-tag :type="activityStatusType">{{ activityStatusText }}</el-tag>
          </div>
          <dl>
            <div><dt>活动时间</dt><dd>{{ formatDate(activity.beginTime) }} — {{ formatDate(activity.endTime) }}</dd></div>
            <div><dt>{{ practical ? '剩余名额' : endpoint ? '可领份数' : '展示库存' }}</dt><dd>{{ activity.displayStock }} / {{ activity.totalStock }}</dd></div>
            <div v-if="!practical"><dt>每份额度</dt><dd>{{ activity.quotaAmount }} 次 AI 对话</dd></div>
          </dl>
          <el-button
            type="primary"
            :loading="claiming"
            :disabled="claimDisabled"
            @click="claim"
          >{{ claimButtonText }}</el-button>
          <div v-if="claimRecoveryError && !claimStatus" class="processing-hint" role="status">
            领取状态暂未确认，请重试查询后再领取。
            <el-button text :loading="statusLoading" @click="recoverClaimStatus">重试查询状态</el-button>
          </div>
        </div>
        <el-empty v-else-if="!activityLoading" description="输入活动 ID 查询" :image-size="72" />
      </el-card>

      <el-card shadow="never" class="quota-card">
        <template #header>
          <div class="card-header">
            <span>我的 AI 额度</span>
            <el-button text :loading="entitlementsLoading" @click="loadEntitlements">刷新</el-button>
          </div>
        </template>
        <div v-if="entitlements" class="quota-content">
          <div class="quota-number">{{ entitlements.remainingQuota }}</div>
          <div class="quota-caption">剩余对话次数</div>
          <div class="quota-breakdown">
            <span>总额度 {{ entitlements.totalQuota }}</span>
            <span>已使用 {{ entitlements.usedQuota }}</span>
          </div>
          <p v-if="!entitlements.entitlements.length" class="quota-empty">暂无权益，可领取进行中的活动。</p>
          <ul v-else class="entitlement-list">
            <li v-for="(item, index) in entitlements.entitlements" :key="`${item.sourceActivityId}-${index}`">
              <span>活动 {{ item.sourceActivityId }}</span>
              <span>剩余 {{ item.remainingQuota }} / {{ item.totalQuota }}</span>
            </li>
          </ul>
        </div>
      </el-card>
    </div>

    <el-card v-if="claimStatus" shadow="never" class="claim-card">
      <template #header>
        <div class="card-header">
          <span>本次领取结果</span>
          <el-button text :loading="statusLoading" @click="refreshAndPoll">刷新状态</el-button>
        </div>
      </template>
      <el-tag :type="claimStatusType">{{ claimStatusText }}</el-tag>
      <p v-if="claimStatus.status === 'PROCESSING'" class="processing-hint">
        正在等待异步发放，页面会自动查询；也可手动刷新状态。
      </p>
      <p v-if="claimRecoveryError" class="processing-hint" role="status">状态查询暂时失败，可手动刷新重试。</p>
      <p v-if="claimStatus.failReason" class="claim-failure">{{ claimStatus.failReason }}</p>
      <p class="event-id">事件 ID：{{ claimStatus.eventId }}</p>
    </el-card>
  </section>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import {
  claimBenefit,
  getBenefitActivity,
  getBenefitClaimStatus,
  getBenefitClaimStatusByActivity,
  getMyBenefitEntitlements,
  type BenefitActivity,
  type BenefitClaimStatus,
  type BenefitEntitlementSummary
} from '@/api/benefit'

const props = withDefaults(defineProps<{ endpoint?: string, initialId?: number, practical?: boolean, eligible?: boolean }>(), { eligible: true })
const activityIdInput = ref(String(props.initialId ?? 1))
const activity = ref<BenefitActivity | null>(null)
const entitlements = ref<BenefitEntitlementSummary | null>(null)
const claimStatus = ref<BenefitClaimStatus | null>(null)
const activityLoading = ref(false)
const entitlementsLoading = ref(false)
const claiming = ref(false)
const statusLoading = ref(false)
const claimStatusResolved = ref(false)
const claimRecoveryError = ref(false)
const user = useUserStore()
let active = true
let generation = 0
let pollVersion = 0
let entitlementRequest = 0

function isCurrent(owner: number) {
  return active && owner === generation
}

const alreadyClaimed = computed(() =>
  claimStatus.value?.status === 'SUCCESS' ||
  (!!activity.value && !!entitlements.value?.entitlements.some(
    item => item.sourceActivityId === activity.value?.id
  ))
)
const claimDisabled = computed(() =>
  props.eligible === false || !activity.value || activity.value.activityStatus !== 'IN_PROGRESS' ||
  !claimStatusResolved.value || statusLoading.value || entitlementsLoading.value ||
  !entitlements.value || alreadyClaimed.value ||
  claimStatus.value?.status === 'PROCESSING'
)
const claimButtonText = computed(() =>
  alreadyClaimed.value ? (props.practical ? '已报名' : '已领取') : claimStatus.value?.status === 'PROCESSING' ? (props.practical ? '报名中' : '发放中') :
  !claimStatusResolved.value ? '待确认领取状态' : props.eligible === false ? '不符合申请岗位' : props.practical ? '申请实训名额' : '领取权益'
)
const activityStatusText = computed(() => ({
  NOT_STARTED: '未开始', IN_PROGRESS: '进行中', ENDED: '已结束', DISABLED: '已停用'
}[activity.value?.activityStatus || 'DISABLED']))
const activityStatusType = computed(() => activity.value?.activityStatus === 'IN_PROGRESS' ? 'success' : 'info')
const claimStatusText = computed(() => ({
  PROCESSING: props.practical ? '报名处理中' : '发放中', SUCCESS: props.practical ? '报名已确认' : '领取成功', FAILED: props.practical ? '报名失败' : '领取失败'
}[claimStatus.value?.status || 'PROCESSING']))
const claimStatusType = computed(() => claimStatus.value?.status === 'SUCCESS' ? 'success' :
  claimStatus.value?.status === 'FAILED' ? 'danger' : 'warning')

function formatDate(value: string) {
  return new Date(value).toLocaleString('zh-CN')
}

async function loadActivity() {
  const id = Number(activityIdInput.value.trim())
  if (!Number.isSafeInteger(id) || id <= 0) {
    ElMessage.warning('请输入有效的活动 ID')
    return
  }
  const owner = ++generation
  pollVersion++
  activityLoading.value = true
  activity.value = null
  claimStatus.value = null
  claimStatusResolved.value = false
  claimRecoveryError.value = false
  statusLoading.value = false
  claiming.value = false
  try {
    const result = await getBenefitActivity(id, props.endpoint)
    if (result.code !== 0 || !isCurrent(owner)) return
    activity.value = result.data
    activityLoading.value = false
    await recoverClaimStatus()
  } catch {
    // 统一响应拦截器负责提示网络错误。
  } finally {
    if (isCurrent(owner)) activityLoading.value = false
  }
}

async function refreshActivitySnapshot(owner: number) {
  const id = activity.value?.id
  if (!id) return
  try {
    const result = await getBenefitActivity(id, props.endpoint)
    if (result.code === 0 && isCurrent(owner)) activity.value = result.data
  } catch {
    // 已领取状态不因展示库存刷新失败而被撤销。
  }
}

async function loadEntitlements() {
  const request = ++entitlementRequest
  const session = user.sessionRevision
  entitlementsLoading.value = true
  try {
    const result = await getMyBenefitEntitlements(props.endpoint)
    if (result.code === 0 && active && request === entitlementRequest && session === user.sessionRevision) {
      entitlements.value = result.data
    }
  } catch {
    // 统一响应拦截器负责提示网络错误。
  } finally {
    if (active && request === entitlementRequest) entitlementsLoading.value = false
  }
}

async function applyClaimStatus(status: BenefitClaimStatus | null, owner: number) {
  if (!isCurrent(owner)) return
  claimStatus.value = status
  claimStatusResolved.value = true
  claimRecoveryError.value = false
  if (status?.status === 'SUCCESS') {
    pollVersion++
    await Promise.all([refreshActivitySnapshot(owner), loadEntitlements()])
  }
}

async function recoverClaimStatus() {
  const id = activity.value?.id
  if (!id || statusLoading.value) return
  const owner = generation
  statusLoading.value = true
  claimRecoveryError.value = false
  try {
    const result = await getBenefitClaimStatusByActivity(id, props.endpoint)
    if (!isCurrent(owner)) return
    if (result.code !== 0) {
      claimRecoveryError.value = true
      return
    }
    await applyClaimStatus(result.data, owner)
    if (isCurrent(owner) && result.data?.status === 'PROCESSING') {
      void pollClaimStatus(result.data.eventId, owner)
    }
  } catch {
    if (isCurrent(owner)) claimRecoveryError.value = true
  } finally {
    if (isCurrent(owner)) statusLoading.value = false
  }
}

async function refreshClaimStatus(): Promise<boolean> {
  const eventId = claimStatus.value?.eventId
  if (!eventId || statusLoading.value) return false
  const owner = generation
  statusLoading.value = true
  try {
    const result = await getBenefitClaimStatus(eventId, props.endpoint)
    if (!isCurrent(owner) || claimStatus.value?.eventId !== eventId) return false
    if (result.code !== 0) {
      claimRecoveryError.value = true
      return false
    }
    await applyClaimStatus(result.data, owner)
    return isCurrent(owner)
  } catch {
    if (isCurrent(owner)) claimRecoveryError.value = true
    return false
  } finally {
    if (isCurrent(owner)) statusLoading.value = false
  }
}

async function pollClaimStatus(eventId: string, owner: number) {
  const polling = ++pollVersion
  for (let attempt = 0; attempt < 8; attempt++) {
    if (!isCurrent(owner) || polling !== pollVersion ||
      claimStatus.value?.eventId !== eventId || claimStatus.value.status !== 'PROCESSING') return
    await new Promise(resolve => setTimeout(resolve, 1000))
    if (!isCurrent(owner) || polling !== pollVersion) return
    if (!await refreshClaimStatus()) return
  }
}

async function refreshAndPoll() {
  if (!await refreshClaimStatus()) return
  if (claimStatus.value?.status === 'PROCESSING') {
    void pollClaimStatus(claimStatus.value.eventId, generation)
  }
}

async function claim() {
  if (!activity.value || claimDisabled.value || claiming.value) return
  const activityId = activity.value.id
  const quotaAmount = activity.value.quotaAmount
  const owner = generation
  claiming.value = true
  try {
    const result = await claimBenefit(activityId, props.endpoint)
    if (result.code !== 0 || !isCurrent(owner)) return
    ElMessage.success('领取申请已提交')
    claimStatus.value = {
      eventId: result.data.eventId,
      status: result.data.status,
      activityId,
      quotaAmount,
      failReason: null
    }
    await refreshClaimStatus()
    if (claimStatus.value?.status === 'PROCESSING') {
      void pollClaimStatus(result.data.eventId, owner)
    }
  } catch {
    // 统一响应拦截器负责提示网络错误。
  } finally {
    if (isCurrent(owner)) claiming.value = false
  }
}

watch(() => user.userInfo.id, () => {
  generation++
  pollVersion++
  entitlementRequest++
  activity.value = null
  claimStatus.value = null
  entitlements.value = null
  claimStatusResolved.value = false
  claimRecoveryError.value = false
  activityLoading.value = false
  statusLoading.value = false
  entitlementsLoading.value = false
  claiming.value = false
  if (active && user.userInfo.id) {
    void loadActivity()
    void loadEntitlements()
  }
}, { flush: 'sync' })

onMounted(() => {
  void loadActivity()
  void loadEntitlements()
})
onUnmounted(() => { active = false; pollVersion++ })
</script>

<style scoped lang="scss">
.benefit-page {
  width: min(1100px, calc(100% - 32px));
  margin: 0 auto;
  padding: 24px 0 48px;
}
.page-header { margin-bottom: 24px; }
.page-header h1 { margin: 0 0 6px; font-size: 28px; }
.page-header p { margin: 0; color: var(--el-text-color-secondary); }
.benefit-grid { display: grid; grid-template-columns: minmax(0, 2fr) minmax(260px, 1fr); gap: 20px; }
.card-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; font-weight: 600; }
.activity-search { display: flex; gap: 8px; width: 210px; }
.activity-title-row { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.activity-title-row h2 { font-size: 22px; margin: 0; }
.activity-details dl { display: grid; gap: 12px; margin: 24px 0; }
.activity-details dl > div { display: flex; gap: 16px; }
.activity-details dt { min-width: 70px; color: var(--el-text-color-secondary); }
.activity-details dd { margin: 0; }
.quota-number { font-size: 48px; line-height: 1.1; font-weight: 700; color: var(--el-color-primary); }
.quota-caption { color: var(--el-text-color-secondary); margin-top: 4px; }
.quota-breakdown { display: flex; gap: 16px; margin-top: 24px; }
.quota-empty { color: var(--el-text-color-secondary); }
.entitlement-list { margin: 20px 0 0; padding: 0; list-style: none; }
.entitlement-list li { display: flex; justify-content: space-between; gap: 8px; padding: 10px 0; border-top: 1px solid var(--el-border-color-lighter); }
.claim-card { margin-top: 20px; }
.claim-failure { color: var(--el-color-danger); }
.processing-hint { color: var(--el-text-color-secondary); }
.event-id { margin-bottom: 0; color: var(--el-text-color-secondary); overflow-wrap: anywhere; }
@media (max-width: 760px) {
  .benefit-grid { grid-template-columns: 1fr; }
  .card-header { align-items: flex-start; flex-wrap: wrap; }
  .activity-search { width: 100%; }
  .activity-details dl > div { flex-direction: column; gap: 2px; }
}
</style>
