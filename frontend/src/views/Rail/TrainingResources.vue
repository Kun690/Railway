<template>
  <fieldset class="resources"><legend>培训资料库</legend>
    <label>显示范围<select v-model="filter"><option value="">全部</option><option value="PROJECT">项目资料</option>
      <option value="PUBLIC">公共资料</option></select></label>
    <ul v-if="visible.length"><li v-for="f in visible" :key="f.id">
      <span>{{ f.filename }} · {{ f.visibility === 'PUBLIC' ? '公共' : '项目' }}</span>
      <a v-if="f.mediaType !== 'application/zip'" :href="url + '/' + f.id" target="_blank" rel="noopener">预览</a>
      <a :href="url + '/' + f.id + '?download=true'">下载</a></li></ul>
    <p class="library-empty" v-else>当前范围暂无培训资料</p>
    <form v-if="admin" @submit.prevent="upload">
      <label>文件（最多 8 MiB）<input ref="input" type="file" accept=".pdf,.png,.jpg,.jpeg,.mp4,.zip" required /></label>
      <label>发布范围<select v-model="visibility"><option value="PROJECT">项目资料</option><option value="PUBLIC">公共资料</option></select></label>
      <button :disabled="busy">上传资料</button>
    </form><p v-if="message" role="status">{{ message }}</p>
  </fieldset>
</template>
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { trainingGet, trainingPost, type TrainingResource } from '@/api/training'
const props = defineProps<{ endpoint: string, admin: boolean }>()
const emit = defineEmits<{ loaded: [files: TrainingResource[]] }>()
const url = props.endpoint + '/resources'
const files = ref<TrainingResource[]>([]), visibility = ref('PROJECT'), filter = ref('')
const input = ref<HTMLInputElement>(), message = ref(''), busy = ref(false)
const visible = computed(() => files.value.filter(f => !filter.value || filter.value === f.visibility))
async function load() {
  try { files.value = await trainingGet(url); emit('loaded', files.value) } catch (error) { message.value = String(error) }
}
async function upload() {
  const file = input.value?.files?.[0]
  if (!file || busy.value) return
  busy.value = true
  try {
    const data = new FormData()
    data.append('file', file)
    data.append('visibility', visibility.value)
    await trainingPost(url, data)
    input.value!.value = ''
    message.value = '资料已发布'
    await load()
  } catch (error) { message.value = String(error) }
  finally { busy.value = false }
}
onMounted(load)
</script>
