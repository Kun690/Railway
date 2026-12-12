<template>
  <details><summary>发布班次或配置次数包</summary>
    <form @submit.prevent="publish">
      <label>活动类型<select v-model="kind"><option v-if="canTrain" value="PRACTICAL">限额实训</option><option v-if="canTrain" value="DAILY">日常培训</option>
        <option v-if="canOffice" value="OFFICE">办公 AI 次数包</option></select></label>
      <label>名称<input v-model.trim="name" maxlength="128" required /></label>
      <label>开始时间<input v-model="begin" type="datetime-local" required /></label>
      <label>截止时间<input v-model="end" type="datetime-local" required /></label>
      <template v-if="kind !== 'DAILY'">
        <label>可申请岗位<select v-model="role"><option value="">本范围所有岗位</option>
          <option v-for="(label,key) in roleNames" :key="key" :value="key">{{ label }}</option></select></label>
        <label>份数<input v-model.number="capacity" type="number" min="1" required /></label>
      </template>
      <template v-if="kind === 'OFFICE'">
        <label>每份次数<input v-model.number="quota" type="number" min="1" required /></label>
        <label>额度到期时间（可选）<input v-model="expiry" type="datetime-local" /></label>
      </template>
      <button :disabled="busy">发布活动</button>
    </form><p v-if="message" role="status">{{ message }}</p>
  </details>
</template>
<script setup lang="ts">
import { ref } from 'vue'
import { roleNames, trainingPost } from '@/api/training'
const props = defineProps<{ endpoint: string, canOffice: boolean, canTrain: boolean }>()
const emit = defineEmits<{ created: [id: number] }>()
const name = ref(''), kind = ref(props.canTrain ? 'PRACTICAL' : 'OFFICE'), begin = ref(''), end = ref(''), expiry = ref(''), role = ref('')
const capacity = ref(1), quota = ref(2), busy = ref(false), message = ref('')
async function publish() {
  if (busy.value) return
  busy.value = true
  try {
    const id = await trainingPost<number>(props.endpoint + '/activities', {
      activityName: name.value, kind: kind.value, eligibleRole: role.value || null, capacity: capacity.value,
      quotaAmount: quota.value, beginTime: new Date(begin.value), endTime: new Date(end.value),
      expireTime: expiry.value ? new Date(expiry.value) : null
    })
    message.value = '活动已发布'
    emit('created', id)
  } catch (error) { message.value = String(error) }
  finally { busy.value = false }
}
</script>
