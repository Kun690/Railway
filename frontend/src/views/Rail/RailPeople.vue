<template>
  <div class="people-grid">
    <section class="rail-panel directory">
      <p v-if="listMessage" role="status">{{ listMessage }}</p>
      <el-button v-if="listFailed" @click="attempt++">重查名册</el-button>
      <template v-if="people">
        <header>
          <h2>{{ scope.sectionName }}人员 · {{ people.totalSize }} 人</h2>
          <el-input v-model="filter" :prefix-icon="Search" clearable
            :placeholder="people.totalSize > size ? '在本页搜索姓名或编号' : '搜索姓名或人员编号'" aria-label="搜索当前页人员" />
        </header>
        <el-table :data="filtered" :row-class-name="rowClass" @row-click="selectPerson"
          :empty-text="filter ? '本页没有匹配的人员' : '当前职责范围内暂无档案'">
          <el-table-column label="姓名" min-width="102">
            <template #default="{row}">
              <button class="person-link" @click.stop="selectPerson(row)">
                <span aria-hidden="true" class="portrait" :class="{worker:row.personType==='LABOUR'}">{{ row.name.slice(0,1) }}</span>
                {{ row.name }}
              </button>
            </template>
          </el-table-column>
          <el-table-column prop="personNo" label="人员编号" min-width="74" />
          <el-table-column label="档案类型" min-width="86">
            <template #default="{ row }">
              <span class="person-tag" :class="{worker:row.personType==='LABOUR'}">
                {{ row.personType === 'MANAGEMENT' ? '管理人员' : '劳务人员' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column align="right" width="36">
            <template #default><el-icon class="chevron"><ArrowRight /></el-icon></template>
          </el-table-column>
        </el-table>
        <div class="directory-foot">
          <span>{{ filter ? '本页匹配 ' + filtered.length + ' 人' : '共 ' + people.totalSize + ' 条记录' }}</span>
          <el-pagination v-if="people.totalSize > size" v-model:current-page="page"
            :page-size="size" :total="people.totalSize" :pager-count="5" layout="prev, pager, next" />
        </div>
      </template>
    </section>
    <aside v-if="people" ref="profile" class="rail-panel profile">
      <template v-if="selectedId === undefined">
        <h2>{{ people.totalSize > size ? '本页人员构成' : '人员构成' }}</h2>
        <div class="people-summary">
          <div class="people-ring" :class="{empty:!people.result.length}" :style="{ '--share': share + '%' }" aria-hidden="true">
            <div><strong>{{ people.result.length }}</strong><small>{{ people.totalSize > size ? '本页人数' : '总人数' }}</small></div>
          </div>
          <dl class="legend">
            <div><dt>管理人员</dt><dd>{{ managers }} 人</dd></div>
            <div><dt>劳务人员</dt><dd>{{ people.result.length - managers }} 人</dd></div>
          </dl>
        </div>
      </template>
      <template v-else>
        <button class="profile-close" aria-label="关闭档案" @click="selectedId=undefined"><el-icon><Close /></el-icon></button>
        <p v-if="detailMessage" role="status">{{ detailMessage }}</p>
        <el-button v-if="detailFailed" @click="detailAttempt++">重查详情</el-button>
        <article v-if="detail">
          <h3>{{ detail.name }} · 人员档案</h3>
          <dl class="profile-fields">
            <template v-for="[label, value] in fields" :key="label">
              <dt>{{ label }}</dt><dd>{{ value ?? '未登记' }}</dd>
            </template>
          </dl>
          <a v-if="detail.hasCredentialFile" class="credential" :href="railBase + path + '/' + detail.id + '/credential'">
            <el-icon><Download /></el-icon>下载持证材料
          </a>
          <div class="records">
            <TrainingHistory :key="detail.id" :url="trainingUrl(scope) + '/people/' + detail.id" />
          </div>
        </article>
      </template>
    </aside>
  </div>
</template>

<script setup lang="ts">
import { ArrowRight, Close, Download, Search } from '@element-plus/icons-vue'
import { computed, ref, watch } from 'vue'
import TrainingHistory from './TrainingHistory.vue'
import { trainingUrl } from '@/api/training'
import { railBase, railGet, peoplePath, type Person, type PeoplePage, type RailScope } from '@/api/rail'

const props = defineProps<{ scope: RailScope }>()
// The parent keys this component by session and scope. Unmount aborts both watchers.
const path = peoplePath(props.scope)
const page = ref(1)
const size = 20
const attempt = ref(0)
const people = ref<PeoplePage>()
const listMessage = ref('')
const listFailed = ref(false)
const selectedId = ref<number>()
const detail = ref<Person>()
const detailMessage = ref('')
const detailFailed = ref(false)
const detailAttempt = ref(0)
const filter = ref('')
const profile = ref<HTMLElement>()
const filtered = computed(() => {
  const text = filter.value.trim().toLowerCase()
  return (people.value?.result ?? []).filter(row =>
    row.name.includes(text) || row.personNo.toLowerCase().includes(text))
})
const managers = computed(() => people.value?.result.filter(row => row.personType === 'MANAGEMENT').length ?? 0)
const share = computed(() => managers.value * 100 / (people.value?.result.length || 1))
const rowClass = ({ row }: {row: Person}) => row.id === selectedId.value ? 'chosen-person' : ''
function selectPerson(row: Person) {
  selectedId.value = row.id
  if (window.matchMedia('(max-width: 760px)').matches) {
    profile.value?.scrollIntoView({ block: 'start' })
  }
}
watch(filter, () => { selectedId.value = undefined })

watch([page, attempt], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  filter.value = ''
  people.value = undefined
  selectedId.value = undefined
  listFailed.value = false
  listMessage.value = '正在读取人员名册…'
  try {
    const result = await railGet<PeoplePage>(path + '?page=' + page.value + '&size=' + size, controller.signal)
    if (controller.signal.aborted) return
    people.value = result
    listMessage.value = ''
  } catch (error) {
    if (controller.signal.aborted) return
    listFailed.value = true
    listMessage.value = error instanceof Error ? error.message : '名册读取失败'
  }
}, { immediate: true })

watch([selectedId, detailAttempt], async ([id], _, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  detail.value = undefined
  detailFailed.value = false
  detailMessage.value = ''
  if (!id) return
  detailMessage.value = '正在读取档案…'
  try {
    const result = await railGet<Person>(path + '/' + id, controller.signal)
    if (controller.signal.aborted) return
    detail.value = result
    detailMessage.value = ''
  } catch (error) {
    if (controller.signal.aborted) return
    detailFailed.value = true
    detailMessage.value = error instanceof Error ? error.message : '档案读取失败'
  }
})

const fields = computed(() => {
  const p = detail.value
  if (!p) return []
  const specific = p.personType === 'MANAGEMENT'
    ? [['岗位', p.positionName], ['学历', p.education], ['专业', p.speciality], ['专业年限', p.experienceYears]]
    : [['班组', p.team], ['工种', p.tradeName], ['特种作业', p.specialOperation], ['进场日期', p.entryDate], ['退场日期', p.exitDate]]
  return [['编号', p.personNo], ...specific, ['持证情况', p.certificate], ['联系方式', p.contact]]
})
</script>


<style scoped lang="scss">
.people-grid {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(295px, 1fr);
  align-items: start; gap: 22px;
  h2,h3 { font-size: 18px; line-height: 1.5; font-weight: 650; }
  h2::before,h3::before { content: ''; display: inline-block; background: #0aa591; width: 4px; height: 16px; border-radius: 3px; margin-right: 10px; vertical-align: -2px; }
}
.directory {
  header, .directory-foot { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; }
  header { margin-bottom: 22px; }
  .el-input { width: min(215px,100%); height: 38px; }
  .directory-foot { color: var(--quiet); padding-top: 18px; font-size: 13px; }
  :deep(.el-table) {
    border-radius: 9px 9px 0 0;
    .el-table__row { cursor: pointer; }
    td.el-table__cell:last-child .cell { padding: 0 10px 0 0; }
    .chosen-person { --el-table-tr-bg-color: #eefaf7; }
    td.el-table__cell { padding-block: 17px; }
    .el-table__cell:first-child .cell { padding-left: 16px; }
  }
}
.person-link, .credential, .profile-close {
  display: inline-flex; align-items: center; gap: 12px; border: 0; background: none; padding: 0;
}
.person-link { font-weight: 600; text-align: left; }
.person-link:hover { color: var(--teal); }
.portrait,.person-tag { background: #e0f5ed; color: #057b69; }
.worker { background: #fff1dd; color: #98580d; }
.portrait { width: 36px; height: 36px; display: grid; place-items: center; border-radius: 50%; font-size: 15px; font-weight: 600; flex: none; }
.person-tag { display: inline-block; padding: 3px 10px; border-radius: 6px; font-size: 13px; white-space: nowrap; }
.chevron { color: #849ba4; vertical-align: middle; }
.profile { position: relative; overflow-wrap: anywhere; }
.profile-close { position: absolute; top: 16px; right: 14px; width: 32px; height: 32px; justify-content: center; font-size: 18px; color: var(--quiet); border-radius: 8px; }
.profile-close:hover { background: var(--paper); }
.profile h3 { padding-right: 24px; }
.people-summary { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-evenly; gap: 20px; margin: 32px 0 18px; }
.people-ring {
  width: 140px; height: 140px; border-radius: 50%; padding: 15px;
  background: conic-gradient(#079b88 var(--share), #f4b154 0);
  &.empty { background: var(--line); }
  div { display: grid; place-content: center; background: white; border-radius: 50%; height: 100%; text-align: center; }
  strong { font-size: 32px; line-height: 1.25; }
  small { color: var(--quiet); font-size: 13px; }
}
.legend {
  display: grid; gap: 20px; flex: 1 1 124px; max-width: 210px;
  div { display: flex; gap: 10px; justify-content: space-between; }
  dt { color: #4e6573; white-space: nowrap; }
  dt::before { content: ''; display: inline-block; width: 9px; height: 9px; background: #079b88; border-radius: 3px; margin-right: 8px; }
  div:last-child dt::before { background: #f4b154; }
  dd { font-weight: 600; }
}
.profile-fields { display: grid; grid-template-columns: 6em minmax(0,1fr); margin-block: 22px; gap: 13px; }
.profile-fields dt, .records :deep(p) { color: var(--quiet); }
.credential { background: #eaf7f4; border-radius: 8px; padding: 8px 12px; gap: 6px; }
.records { border-top: 1px solid var(--line); margin-top: 22px; padding-top: 18px; }
.records :deep(h3) { font-size: 15px; margin-bottom: 10px; }
.records :deep(ul) { padding-inline-start: 18px; }
@media (max-width: 1130px) {
  .people-summary { flex-direction: column; }
  .legend { flex: auto; width: 100%; }
}
@media (max-width: 760px) {
  .people-grid { grid-template-columns: minmax(0,1fr); gap: 14px; }
  .directory header { margin-bottom: 14px; }
  .directory .el-input { width: 100%; }
  .people-summary { flex-direction: row; margin: 22px 0 6px; }
  .legend { flex: 1; min-width: 114px; }
  .people-ring { width: 110px; height: 110px; padding: 12px; }
  .portrait { width: 28px; height: 28px; font-size: 13px; }
  .person-link { gap: 6px; }
  .person-tag { padding-inline: 5px; font-size: 12px; }
  .directory :deep(.el-table) {
    .cell, .el-table__cell:first-child .cell { padding-inline: 5px; }
    td.el-table__cell { padding-block: 14px; }
  }
}
</style>
