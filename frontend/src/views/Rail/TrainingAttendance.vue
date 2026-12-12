<template>
  <fieldset class="attendance"><legend>实际出勤登记</legend>
    <button @click="load">刷新参训名册</button>
    <form @submit.prevent="record">
      <label>实际参加人员<select v-model="selected" aria-label="实际参加人员" multiple required>
        <option v-for="p in people" :key="p.id" :value="p.id">{{ p.name }} · {{ p.personNo }}{{ p.trainingDate ? ' · 已登记' : '' }}</option>
      </select></label>
      <label>培训日期<input v-model="day" type="date" required /></label>
      <label>培训内容<textarea v-model.trim="content" maxlength="500" required /></label>
      <label>成绩或考核结果<input v-model.trim="grade" maxlength="48" /></label>
      <label>培训资料<select v-model="resource" aria-label="培训资料"><option :value="null">无</option>
        <option v-for="file in resources" :key="file.id" :value="file.id">{{ file.filename }}</option></select></label>
      <button :disabled="busy || !selected.length">保存出勤</button>
    </form><p v-if="message" role="status">{{ message }}</p>
  </fieldset>
</template>
<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { trainingGet, trainingPost, type TrainingResource, type TrainingActivity } from '@/api/training'
const props = defineProps<{ endpoint: string, activity: TrainingActivity, resources: TrainingResource[] }>()
const url = props.endpoint + '/activities/' + props.activity.id
const people = ref<{ id: number, name: string, personNo: string, trainingDate?: string }[]>([])
const selected = ref<number[]>([]), day = ref(''), content = ref(''), grade = ref(''), resource = ref<number | null>(null)
const busy = ref(false), message = ref('')
async function load() {
  try { people.value = await trainingGet(url + '/people') } catch (error) { message.value = String(error) }
}
async function record() {
  if (busy.value) return
  busy.value = true
  try {
    await trainingPost(url + '/attendance', { people: selected.value, day: day.value, content: content.value,
      grade: grade.value, resource: resource.value })
    selected.value = []
    message.value = '出勤已写入人员档案'
    await load()
  } catch (error) { message.value = String(error) }
  finally { busy.value = false }
}
onMounted(load)
</script>
