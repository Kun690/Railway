<template>
  <details><summary>调整活动名称、时间或状态</summary>
    <form @submit.prevent="save">
      <label>活动名称<input v-model.trim="name" required maxlength="128" /></label>
      <label>起始时间<input v-model="start" type="datetime-local" step="1" required /></label>
      <label>结束时间<input v-model="end" type="datetime-local" step="1" required /></label>
      <label v-if="activity.kind !== 'DAILY'">申请状态<select v-model="status"><option :value="1">开放申请</option><option :value="2">暂停申请</option></select></label>
      <button :disabled="busy">保存配置</button>
      <button type="button" @click="emit('saved', activity.id)">重读配置</button>
    </form><p v-if="message" role="status">{{ message }}</p>
  </details>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import axios from 'axios'
import type { ApiResult } from '@/api/benefit'
import type { TrainingActivity } from '@/api/training'
const props = defineProps<{ endpoint: string, activity: TrainingActivity }>()
const emit = defineEmits<{ saved: [id: number] }>()
function local(value: string) {
  const date = new Date(value)
  return new Date(+date - date.getTimezoneOffset() * 60000).toISOString().slice(0, 19)
}
const name = ref(props.activity.activityName), status = ref(props.activity.status)
const start = ref(local(props.activity.beginTime)), end = ref(local(props.activity.endTime))
const busy = ref(false), message = ref('')
async function save() {
  if (busy.value) return
  busy.value = true
  try {
    const { data } = await axios.put<ApiResult<boolean>>(props.endpoint + '/activities/' + props.activity.id, {
      version: props.activity.version, activityName: name.value, status: status.value,
      beginTime: new Date(start.value), endTime: new Date(end.value)
    })
    if (data.code !== 0) throw new Error(data.msg)
    emit('saved', props.activity.id)
  } catch (error) { message.value = String(error) }
  finally { busy.value = false }
}
</script>
