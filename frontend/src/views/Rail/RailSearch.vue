<template>
  <p class="result-count" role="status">{{ status || ('共 ' + total + ' 条') }}</p>
  <ul class="result-list" v-if="!status">
    <li v-if="!rows.length" class="no-results">当前范围内没有匹配的记录</li>
    <li v-for="row in rows" :key="row.id || row.requestNo">
      <button v-if="category==='cases'" @click="openCase(row.id)">{{ row.title }}</button>
      <span v-else-if="category==='people'">{{ row.name }} · {{ row.personNo }}</span>
      <span v-else>{{ row.specName }} · {{ row.quantity }} {{ row.unit }} · {{ row.documentLine }} · {{ row.requestNo }}</span>
    </li>
  </ul>
  <el-pagination v-if="total>10" v-model:current-page="page" :total="total" :page-size="10" layout="prev, pager, next" />
  <el-dialog width="min(560px,92vw)" v-model="opened" :title="detail?.title || '案例详情'">
    <p>{{ detail?.content }}</p>
    <a v-if="detail?.resourceId" :href="communityUrl()+'/post/'+detail.id+'/attachment'" target="_blank" rel="noopener">查看案例附件</a>
  </el-dialog>
</template>
<script setup lang="ts">
import { ref, watch, toRefs, onBeforeUnmount } from 'vue'
import { railGet, peoplePath, type RailScope } from '@/api/rail'
import { communityUrl, type FeedPost } from '@/api/community'
const props = defineProps<{scope: RailScope; category:string; query:string; revision:number}>()
const root = peoplePath(props.scope).replace(/\/people$/, '')
const {category,query,revision}=toRefs(props)
const page=ref(1), total=ref(0)
const rows = ref<Record<string,string>[]>([]), status = ref(''), opened = ref(false), detail = ref<FeedPost>()
const life = new AbortController()
onBeforeUnmount(() => life.abort())
watch([category,query,revision], () => { page.value=1 })
watch([category,page,query,revision], async (_,__,cleanup) => {
  const request=new AbortController()
  cleanup(() => request.abort())
  status.value='正在查询…'
  rows.value=[]; total.value=0
  try {
    const params=new URLSearchParams({q:query.value,page:String(page.value)})
    const result=await railGet<{result:Record<string,string>[];totalSize:number}>(root+'/search/'+category.value+'?'+params,request.signal)
    if (request.signal.aborted) return
    rows.value=result.result; total.value=result.totalSize; status.value=''
  } catch(e) { if (!request.signal.aborted) status.value=e instanceof Error ? e.message : '查询失败' }
},{immediate:true})
async function openCase(id:string) {
  try {
    const result=await railGet<FeedPost>(root+'/community/post/'+id,life.signal)
    if (!life.signal.aborted) { detail.value=result; opened.value=true }
  } catch(e) { if (!life.signal.aborted) status.value=e instanceof Error ? e.message : '案例读取失败' }
}
</script>
