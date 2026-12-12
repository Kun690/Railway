<template>
  <h3>已登记培训</h3>
  <p v-if="message" role="status">{{ message }}</p>
  <ul v-else><li v-for="r in records" :key="r.activityId">{{ r.trainingDate }} · {{ r.activityName }} · {{ r.content }}
    <span v-if="r.grade"> · {{ r.grade }}</span>
    <a v-if="r.resourceId" :href="url.replace(/\/people\/\d+$/, '/resources/' + r.resourceId)" target="_blank" rel="noopener">培训资料</a></li></ul>
</template>
<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import { trainingGet } from '@/api/training'
const props = defineProps<{ url: string }>()
const records = ref<{ activityId: number, activityName: string, trainingDate: string, content: string, grade: string, resourceId?: number }[]>([])
const message = ref('正在读取培训记录…')
const controller = new AbortController()
onMounted(async () => {
  try {
    records.value = await trainingGet(props.url, controller.signal)
    message.value = records.value.length ? '' : '尚无已登记的培训'
  } catch (error) { if (!controller.signal.aborted) message.value = String(error) }
})
onUnmounted(() => controller.abort())
</script>
