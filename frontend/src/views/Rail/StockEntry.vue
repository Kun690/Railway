<template>
  <form v-if="stock.writable" class="entry rail-panel" @submit.prevent="submit">
    <fieldset :disabled="busy || !!pending">
      <legend>登记物资单</legend>
      <label>业务类型<select v-model="kind">
        <option value="RECEIPT">到货入库</option><option value="ISSUE">现场领用</option>
        <option v-if="stock.transferable && targets.length" value="TRANSFER">跨库调拨</option>
      </select></label>
      <label v-if="kind === 'TRANSFER'">接收库位<select v-model.number="target">
        <option v-for="s in targets" :key="s.id" :value="s.id">{{ s.depotName }}</option>
      </select></label>
      <label v-if="kind === 'RECEIPT'">业务来源<select v-model="receiptSource">
        <option value="PURCHASE">采购到货</option><option value="RETURN">退料归库</option>
      </select></label>
      <label>数量（{{ stock.unit }}）<input required v-model.trim="quantity" inputmode="decimal" placeholder="0.00" /></label>
      <label>凭据行号<input required maxlength="64" v-model.trim="line" placeholder="交接单号及行号" /></label>
    </fieldset>
    <p v-if="pending">待确认 · {{ pending.documentLine }} · {{ pending.quantity }} {{ stock.unit }} · 请求号 {{ pending.token }}</p>
    <el-button native-type="submit" type="primary" :loading="busy">{{ pending ? '重试原单' : '确认登记' }}</el-button>
    <p role="status">{{ message }}</p>
  </form>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { railGet } from '@/api/rail'
import { postRail, type Command, type Movement, type Stock } from '@/api/stock'
import { useUserStore } from '@/stores/user'

const props = defineProps<{ project: number; stock: Stock; stocks: Stock[] }>()
const emit = defineEmits<{ saved: [] }>()
const base = '/projects/' + props.project
const storageKey = ['rail-pending', useUserStore().userInfo.id, props.project, props.stock.id].join('/')
const pending = ref<Command>()
try { pending.value = JSON.parse(sessionStorage.getItem(storageKey) || 'null') } catch { sessionStorage.removeItem(storageKey) }
const kind = ref<Command['kind']>(pending.value?.kind || 'RECEIPT')
const target = ref<number | null>(pending.value?.toId ?? null)
const receiptSource = ref<'PURCHASE' | 'RETURN'>(pending.value?.source === 'RETURN' ? 'RETURN' : 'PURCHASE')
const quantity = ref(pending.value?.quantity || '')
const line = ref(pending.value?.documentLine || '')
const busy = ref(false)
const message = ref('')
const life = new AbortController()
onUnmounted(() => life.abort())
const targets = computed(() => props.stocks.filter(s => s.transferable && s.specId === props.stock.specId && s.id !== props.stock.id))
watch(targets, list => {
  if (!list.some(s => s.id === target.value)) target.value = list[0]?.id ?? null
}, { immediate: true })

async function submit() {
  if (busy.value) return
  busy.value = true
  message.value = ''
  try {
    let cmd = pending.value
    if (!cmd) {
      if (!/^[0-9]{1,16}(\.[0-9]{1,2})?$/.test(quantity.value) || !/[1-9]/.test(quantity.value) || !line.value) {
        message.value = '请填写凭据行号和有效正数，数量最多两位小数。'
        return
      }
      const token = await railGet<string>(base + '/stock-token', life.signal)
      if (life.signal.aborted) return
      cmd = { token, specId: props.stock.specId, kind: kind.value, quantity: quantity.value, documentLine: line.value,
        source: kind.value === 'RECEIPT' ? receiptSource.value : kind.value === 'ISSUE' ? 'SITE' : 'HANDOVER',
        fromId: kind.value === 'RECEIPT' ? null : props.stock.id,
        toId: kind.value === 'RECEIPT' ? props.stock.id : kind.value === 'TRANSFER' ? target.value : null }
      sessionStorage.setItem(storageKey, JSON.stringify(cmd))
      pending.value = cmd
    }
    const result = await postRail<Movement>(base + '/stock-movements', cmd)
    if (life.signal.aborted) return
    if (result.code === 999) return
    if (result.code !== 0 && result.code !== 4201) {
      message.value = (result.msg || '提交结果待确认') + '，请用原单重试。'
      return
    }
    sessionStorage.removeItem(storageKey)
    pending.value = undefined
    if (result.code !== 0) { message.value = result.msg; return }
    message.value = '已登记 · ' + result.data.documentLine + ' · 流水号 ' + result.data.requestNo
    quantity.value = ''
    line.value = ''
    emit('saved')
  } catch {
    if (!life.signal.aborted) message.value = pending.value ? '提交结果待确认，请用原单重试。' : '取号失败，请重试。'
  } finally { busy.value = false }
}
</script>
