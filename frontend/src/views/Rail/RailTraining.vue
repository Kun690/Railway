<template>
  <section class="training">
    <TrainingPublish v-if="admin || manager" :endpoint="endpoint" :can-train="admin" :can-office="manager" @created="loadActivities" />
    <label class="rail-panel training-select">班次或次数包
      <select v-model="selected" aria-label="班次或次数包">
        <option v-for="a in activities" :key="a.id" :value="a.id">{{ kindNames[a.kind] }} · {{ a.activityName }}</option>
      </select>
    </label>
    <p v-if="message" role="status">{{ message }}</p>
    <button v-if="failed" @click="loadActivities()">重查活动</button>
    <template v-if="activity">
      <TrainingSettings v-if="activity.section === scope.sectionId && (activity.kind === 'OFFICE' ? manager : admin)"
        :key="activity.id + '/' + revision" :endpoint="endpoint" :activity="activity" @saved="loadActivities" />
      <BenefitView v-if="activity.kind !== 'DAILY'" :key="activity.id + '/' + revision" :initial-id="activity.id" :endpoint="endpoint"
        :practical="activity.kind === 'PRACTICAL'" :eligible="!activity.eligibleRole || roles.includes(activity.eligibleRole)" />
      <TrainingAttendance v-if="admin && activity.kind !== 'OFFICE'" :key="'attendance-' + activity.id"
        :endpoint="endpoint" :activity="activity" :resources="files" />
    </template>
    <TrainingResources :endpoint="endpoint" :admin="admin" @loaded="files = $event" />
  </section>
</template>
<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useUserStore } from '@/stores/user'
import { kindNames, trainingGet, trainingUrl, type TrainingActivity, type TrainingResource } from '@/api/training'
import type { RailScope } from '@/api/rail'
import BenefitView from '../BenefitView.vue'
import TrainingPublish from './TrainingPublish.vue'
import TrainingSettings from './TrainingSettings.vue'
import TrainingAttendance from './TrainingAttendance.vue'
import TrainingResources from './TrainingResources.vue'
const props = defineProps<{ scope: RailScope }>()
const endpoint = trainingUrl(props.scope)
const roles = props.scope.roles.split(',')
const manager = roles.includes('SAFETY_DIRECTOR') || roles.includes('SAFETY_OFFICER')
const admin = roles.includes('TRAINING_ADMIN')
const activities = ref<TrainingActivity[]>([])
const files = ref<TrainingResource[]>([])
const selected = ref<number>()
const selectionKey = ['rail-training-activity', useUserStore().userInfo.id, props.scope.projectId, props.scope.sectionId].join('/')
watch(selected, id => { if (id) sessionStorage.setItem(selectionKey, String(id)) })
const activity = computed(() => activities.value.find(a => a.id === selected.value))
const message = ref(''), failed = ref(false)
const controller = new AbortController()
let request = 0
const revision = ref(0)
async function loadActivities(id?: number) {
  const current = ++request
  try {
    const rows = await trainingGet<TrainingActivity[]>(endpoint + '/activities', controller.signal)
    if (controller.signal.aborted || current !== request) return
    activities.value = rows
    revision.value++
    const preferred = id ?? selected.value ?? Number(sessionStorage.getItem(selectionKey))
    selected.value = rows.find(row => row.id === preferred)?.id ?? rows[0]?.id
    message.value = rows.length ? '' : '此范围暂无班次或次数包'
    failed.value = false
  } catch (error) {
    if (!controller.signal.aborted && current === request) { failed.value = true; message.value = String(error) }
  }
}
onMounted(() => loadActivities())
onUnmounted(() => controller.abort())
</script>
