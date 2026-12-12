<template>
    <section class="ai-bank-sse-page" :class="{ railway: !!scope }">
        <div class="ai-toolbar">
            <div>
                <h2>{{ scope ? "现场 AI 助手" : "AI 对话与对账说明" }}</h2>
                <p v-if="scope">本项目可用额度 {{ quota ?? "…" }} 次，每次问答或生成日报消耗一次。</p>
                <p v-else>昨日对账说明使用你自己的内部交易流水，每次生成消耗 1 次 AI 额度。</p>
            </div>
            <el-button v-if="!scope || facts" type="primary" :disabled="!connected || busy" :loading="reconciling" @click="generateReconciliation">
                {{ scope ? "生成昨日施工日报" : "生成昨日对账说明" }}
            </el-button>
        </div>
        <section v-if="scope" class="daily-facts">
            <h3>昨日台账 <small>{{ facts?.date }}</small></h3>
            <p v-if="reportError" role="alert">{{ reportError }} <button @click="loadFacts">重试</button></p>
            <template v-if="facts">
                <p>{{ scope.projectName }} · 授权标段 {{ facts.sections.map(sectionLabel).join('、') }} · 汇总于 {{ facts.computedAt.slice(0,19).replace("T"," ") }}（北京时间）</p>
                <table><thead><tr><th>规格／单位</th><th>期初</th><th>到货</th><th>领用</th><th>调拨笔数</th><th>调拨量</th><th>调拨净量</th><th>结存</th></tr></thead>
                <tbody><tr v-for="r in facts.stock" :key="r.specName"><td data-label="规格／单位">{{ r.specName }}／{{ r.unit }}</td><td data-label="期初">{{ quantity(r.opening) }}</td><td data-label="到货">{{ quantity(r.received) }}</td><td data-label="领用">{{ quantity(r.issued) }}</td><td data-label="调拨笔数">{{ r.transfers }}</td><td data-label="调拨量">{{ quantity(r.transferred) }}</td><td data-label="调拨净量">{{ quantity(r.transferNet) }}</td><td data-label="结存">{{ quantity(r.closing) }}</td></tr></tbody></table>
                <p>实训报名 {{ facts.training.registrations }} 人次 · 实训到场 {{ facts.training.practicalAttendance }} 人次 · 日常出勤 {{ facts.training.dailyAttendance }} 人次 · 已结束实训待核出勤 {{ facts.training.missingAttendance }} 人次</p>
                <div class="facts-links"><button :aria-pressed="selectedKind===k.id" v-for="k in kinds" :key="k.id" @click="showSource(k.id)">核对{{ k.label }}</button></div>
                <p v-if="sourceMessage" role="status">{{ sourceMessage }}</p>
                <ul><li v-for="row in sourceRows" :key="row.requestNo || row.activityId+'/'+row.personId">
                    <template v-if="selectedKind==='stock'">{{ row.documentLine }} · {{ row.requestNo }} · {{ row.specName }} {{ row.quantity }} {{ row.unit }}</template>
                    <template v-else>{{ row.activityName }} · 档案 {{ row.personId }} · {{ row.name }} · {{ row.trainingDate || row.registeredAt }} {{ row.grade }}</template>
                </li></ul>
                <button v-if="sourcePage>1" @click="showSource(selectedKind,sourcePage-1)">上一页</button>
                <button v-if="hasMore" @click="showSource(selectedKind,sourcePage+1)">下一页</button>
            </template>
        </section>
        <button class="cancel-answer" v-if="scope && busy" @click="cancelGeneration">取消生成</button>
        <div class="connection-status" :class="{ connected, busy }" role="status">{{ busy ? 'AI 正在生成，请稍候…' : connected ? (scope ? '已连接，可以发送问题或生成昨日说明' : '已连接，可以发送问题或生成对账说明') : '正在连接 AI 服务…' }}</div>
        <div class="communicate-content-box">
            <div v-for="(communicate, index) in communicateList" :key="index" :class="`communicate-item ${communicate.type === 'user' ? 'my-question' : ''}`">
                <div></div>
                <div v-if="communicate.mdMessage" class="communicate-content" v-html="communicate.mdMessage"></div>
                <div v-else class="communicate-content">{{ communicate.message }}</div>
                <div></div>
            </div>
        </div>
        <div class="communicate-publisher">
            <label class="question-label" for="ai-question-input">向 AI 提问</label>
            <el-input id="ai-question-input" v-model="question" placeholder="请输入问题" :disabled="busy" size="large" style="width: 100%" @keydown.enter="sendMsg">
                <template #suffix>
                    <el-button style="margin-right: 12px;" type="primary" :disabled="!connected || busy" @click="sendMsg">
                        发送
                        <el-icon><Top /></el-icon>
                    </el-button>
                </template>
            </el-input>
        </div>
    </section>
</template>

<script setup lang="ts">
    import { onMounted, ref, onUnmounted } from 'vue';
    import { ElMessage } from 'element-plus';
    import { Top } from '@element-plus/icons-vue';
    // @ts-ignore
    import mkKatex from 'markdown-it-katex'; 
    import MarkdownIt from 'markdown-it';
    import { railBase, railGet, peoplePath, type RailScope } from '@/api/rail'
    import { disconnectRailStream, generateDailyReconciliation, getAiStreamUrl, sendAiQuestion } from '@/api/ai';

    const props = defineProps<{ scope?: RailScope; scopes?: RailScope[] }>()
    const sectionLabel = (id: number) => props.scopes?.find(s => s.projectId===props.scope?.projectId && s.sectionId===id)?.sectionName || String(id)
    const quantity = (value: string | number) => {
        const [whole, fraction = ''] = String(value).split('.')
        return whole + '.' + fraction.padEnd(2,'0')
    }
    const root = props.scope && peoplePath(props.scope).replace(/\/people$/, '')
    const life = new AbortController()
    type Facts = { date:string; sections:number[]; computedAt:string; stock:Record<string,string>[]; training:Record<string,number> }
    const kinds = [{id:'stock',label:'物资单据'},{id:'claims',label:'实训报名'},{id:'training',label:'出勤登记'},{id:'pending',label:'待核出勤'}]
    const selectedKind = ref(''), sourcePage=ref(1), hasMore=ref(false)
    const sourceRows = ref<Record<string,string>[]>([]), sourceMessage=ref('')
    let sourceRequest=0
    async function showSource(kind:string, page=1) {
        if (!root || !facts.value) return
        const request=++sourceRequest
        selectedKind.value=kind; sourcePage.value=page; sourceRows.value=[]; hasMore.value=false; sourceMessage.value='正在读取…'
        try {
            const result=await railGet<{rows:Record<string,string>[];hasMore:boolean}>(root+'/report/yesterday/'+kind+'?date='+facts.value.date+'&page='+page,life.signal)
            if (request!==sourceRequest || life.signal.aborted) return
            sourceRows.value=result.rows; hasMore.value=result.hasMore; sourceMessage.value=result.rows.length ? '' : '此范围没有记录'
        } catch(e) { if (request===sourceRequest && !life.signal.aborted) sourceMessage.value=e instanceof Error ? e.message : '读取失败' }
    }
    const facts = ref<Facts>(), reportError = ref(''), quota = ref<number>()
    let path: string | undefined
    async function loadFacts() {
        if (!root) return
        try { facts.value=await railGet<Facts>(root+'/report/yesterday',life.signal); reportError.value='' }
        catch(e) { if (!life.signal.aborted) reportError.value=e instanceof Error ? e.message : '读取昨日台账失败' }
    }
    async function refreshQuota() {
        if (!root || life.signal.aborted) return
        try { quota.value=(await railGet<{remainingQuota:number}>(root+'/training/entitlements/me',life.signal)).remainingQuota }
        catch { quota.value=undefined }
    }
    function closeStream() {
        eventSourceRef.value?.close()
        if (path) void disconnectRailStream(path).catch(() => {})
    }
    function cancelGeneration() {
        resetGeneration('已取消生成。')
    }
    function resetGeneration(message: string) {
        requestSequence++
        failRequest(message)
        closeStream()
        connected.value=false
        initSseEvent()
    }
    type Conversation = { type: 'user' | 'ai'; message: string; mdMessage?: string };
    const eventSourceRef = ref<EventSource>();
    const communicateList = ref<Conversation[]>([]);
    const question = ref<string>('');
    const connected = ref(false);
    const busy = ref(false);
    const reconciling = ref(false);
    let activeAnswerIndex: number | null = null;
    let streamTimeout: ReturnType<typeof setTimeout> | undefined;
    let disposed = false;
    let requestSequence = 0;
    const markdown = new MarkdownIt({ html: false, linkify: true });
    markdown.use(mkKatex);

    onMounted(() => {
        initSseEvent();
        void loadFacts(); void refreshQuota();
        communicateList.value.push({
            type: 'ai',
            message: props.scope ? '可以输入现场业务问题。' : '您好，我是银行AI对话助手，有问题可以问我哦~',
            mdMessage: ''
        })
    });

    onUnmounted(() => {
        disposed = true;
        life.abort(); closeStream();
        clearTimeout(streamTimeout);
    })

    const initSseEvent = () => {

        //  建立SSE连接
        path = root ? railBase+root+'/ai/'+crypto.randomUUID() : undefined
        const stream = new EventSource(getAiStreamUrl(path), { withCredentials: true });

        eventSourceRef.value=stream;
        // 开启
        stream.onopen = () => { if (!disposed && stream === eventSourceRef.value) connected.value = true; }
                
        // 更新
        eventSourceRef.value.onmessage = (event: MessageEvent) => {
            if (disposed || stream !== eventSourceRef.value) return;
            const { data } = event;
            if (data === '[DONE]') {
                finishRequest();
                return;
            }
            try {
                const content = JSON.parse(data).choices?.[0]?.delta?.content;
                if (typeof content === 'string' && activeAnswerIndex !== null) {
                    const answer = communicateList.value[activeAnswerIndex];
                    answer.message += content;
                    answer.mdMessage = markdown.render(answer.message);
                }
            } catch {
                failRequest('AI 响应格式异常，请重试。');
            }
        };

        eventSourceRef.value.onerror = () => {
            if (disposed || stream !== eventSourceRef.value) return;
            connected.value = false;
            if (busy.value) failRequest('连接中断，回答可能不完整；连接恢复后可重试。');
        };
    }

    const sendMsg = async () => {
        const content = question.value.trim();
        if (!content) { ElMessage.warning('问题不能为空'); return; }
        if (!beginRequest(content, false)) return;
        const currentRequest = requestSequence;
        try {
            const result = await sendAiQuestion(content,path);
            if (disposed || currentRequest !== requestSequence) return;
            if (result.code === 0) {
                if (question.value.trim() === content) question.value = '';
            } else failRequest(`本次请求未受理：${result.msg || '请稍后重试'}`);
        } catch {
            if (!disposed && currentRequest === requestSequence) failRequest('本次请求发送失败，请稍后重试。');
        }
    }

    async function generateReconciliation() {
        if (!beginRequest(props.scope ? '说明昨日物资与培训台账。' : '请根据我昨日的内部交易流水生成对账说明。', true)) return;
        const currentRequest = requestSequence;
        try {
            const result = await generateDailyReconciliation(path);
            if (!disposed && currentRequest === requestSequence && result.code !== 0) failRequest(`本次请求未受理：${result.msg}`);
        } catch {
            if (!disposed && currentRequest === requestSequence) failRequest('对账说明请求发送失败，请稍后重试。');
        }
    }

    function beginRequest(content: string, reconciliation: boolean) {
        if (!connected.value || busy.value) return false;
        requestSequence++;
        busy.value = true;
        reconciling.value = reconciliation;
        communicateList.value.push({ type: 'user', message: content, mdMessage: markdown.render(content) });
        communicateList.value.push({ type: 'ai', message: '', mdMessage: '' });
        activeAnswerIndex = communicateList.value.length - 1;
        streamTimeout = setTimeout(() => {
            const message = '等待 AI 响应超时，已有回答可能不完整。';
            // 铁路问答按连接标识推送，超时后换一条流，隔离旧回答的迟到片段。
            if (props.scope) resetGeneration(message);
            else failRequest(message);
        }, 180000);
        return true;
    }

    function finishRequest() {
        clearTimeout(streamTimeout);
        busy.value = false;
        reconciling.value = false;
        activeAnswerIndex = null;
        void refreshQuota();
    }

    function failRequest(message: string) {
        if (activeAnswerIndex !== null) {
            const answer = communicateList.value[activeAnswerIndex];
            answer.message += `\n\n${message}`;
            answer.mdMessage = markdown.render(answer.message);
        }
        finishRequest();
    }

</script>
<style lang="scss" scoped>
.ai-bank-sse-page {
    height: 100%;
    width: 100%;
    background-color: #fff;
    padding: 24px;
    border-radius: 4px;
    position: relative;
    .ai-toolbar { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px; }
    .ai-toolbar h2 { margin: 0 0 8px; font-size: 20px; }
    .ai-toolbar p, .connection-status { color: var(--el-text-color-secondary); font-size: 14px; }
    .connection-status { margin: 12px 0; }
    .communicate-content-box {
        width: 856px;
        margin: auto;
        max-width: calc(100% - 48px);
        max-height: calc(100% - 190px);
        overflow: auto;
        .communicate-item {
            display: flex;
            margin-bottom: 8px;
            .communicate-content {
                max-width: calc(100% - 150px);
                padding: 10px 16px;
                background-color: rgb(247, 247, 247);
                border-radius: 8px;
                color: #1A202C;
                strong {
                    font-weight: bold;
                }
                li::marker {
                    line-height: 18px;
                }
            }
        }
        .my-question {
            justify-content: end;
            .communicate-content {
                background-color: #C5D7FF;
            }
        }
    }
    .communicate-publisher {
        .question-label { display: block; margin-bottom: 6px; text-align: left; font-size: 14px; }
        text-align: center;
        position: absolute;
        bottom: 24px;
        left: 50%;
        transform: translateX(-50%);
        width: 768px;
        max-width: calc(100% - 92px);
        :deep(.el-input--large .el-input__wrapper) {
            padding: 10px 15px;
            border-radius: 12px;
        }
    }
}
.ai-bank-sse-page.railway {
    height: auto;
    .communicate-publisher { position: static; transform: none; width: 100%; max-width: 100%; margin-top: 16px; }
    .communicate-content-box { width:100%; max-width:100%; max-height:52vh; }
    .communicate-content { overflow-wrap:anywhere; }
    .ai-toolbar { margin-bottom:16px; }
}
.daily-facts button { background:white; border:1px solid #8197aa; border-radius:4px; color:#234a66; padding:5px 10px; cursor:pointer; }
.daily-facts table { border-collapse:collapse; margin:12px 0; font-variant-numeric:tabular-nums; }
.daily-facts th { border-bottom:1px solid #c6d3dc; }
.daily-facts { padding:12px; background:#f4f8fa; overflow-x:auto; }
.facts-links { display:flex; flex-wrap:wrap; gap:8px; }
.daily-facts th,.daily-facts td { padding:6px 10px; text-align:left; }
@media (max-width: 600px) {
    .ai-bank-sse-page.railway {
        padding: 12px;
        .communicate-content-box .communicate-item .communicate-content { max-width: 100%; }
    }
    .daily-facts table, .daily-facts tbody { display: block; }
    .daily-facts thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
    .daily-facts tr { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 12px; border-top: 1px solid #c6d3dc; padding: 8px 0; }
    .daily-facts td { padding: 0; }
    .daily-facts td:first-child { grid-column: 1 / -1; }
    .daily-facts td::before { display: block; content: attr(data-label); font-size: 12px; color: #4b6579; }
}
</style>
<style lang="scss">
.communicate-item {
    .communicate-content {
        p {
            margin-bottom: 10px
        }
        strong {
            font-weight: bold;
        }
        ol {
            margin: 8px 0;
            li {
                margin-bottom: 4px
            }
        }
        pre > code {
            white-space: pre-wrap;
        }
    }
}
</style>
