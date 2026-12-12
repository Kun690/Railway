<template>
    <section class="transfer-data">
        <div class="reconciliation-header">
            <el-button type="success" :disabled="reconciliationLoading" @click="showReconciliationResult">收支汇总</el-button>
            <el-button :loading="reconciliationLoading" @click="getReconciliationData">刷新汇总</el-button>
            <el-button type="primary" plain @click="router.push('/project')">AI 昨日对账说明</el-button>
            <span class="time">{{ time ? `汇总截至：${time}` : '尚未取得汇总数据' }}</span>
            <div class="reconciliation-hint">汇总覆盖本人的全部内部交易流水，未核对微信或支付宝的外部账单。</div>
        </div>
        <div class="search">
            <el-form :inline="true">
                <el-form-item label="交易类型">
                    <el-select
                        v-model="tradeType"
                        placeholder="请选择类型"
                        style="width: 240px"
                        :clearable="true"
                        >
                        <el-option
                            v-for="item in tradeTypeList"
                            :key="item.value"
                            :label="item.name"
                            :value="item.value"
                        />
                        </el-select>
                </el-form-item>
                <el-form-item label="时间">
                    <el-date-picker
                        type="daterange"
                        range-separator="~"
                        start-placeholder="开始时间"
                        end-placeholder="结束时间"
                        v-model="timeRange"
                    />
                </el-form-item>
                <el-form-item>
                    <el-button type="primary" @click="getTransferData">搜索</el-button>
                </el-form-item>
            </el-form>
        </div>
        <div>
            <TransferTable :tradeTableData="tradeTableData"></TransferTable>
        </div>
        <el-dialog
            v-model="reconciliationDialogVisible"
            width="min(760px, 95vw)"
            title="全部内部交易收支汇总"
        >
            <template #title>
                <div class="reconciliation-dialog-header">
                    <div>总收入：{{ totalData.revenue }} 元</div>
                    <div>总支出：{{ totalData.pay }} 元</div>
                </div>
            </template>

            <div class="reconciliation-dialog-content">
                <div class="data-detail-item">
                    <div class="chart-caption">收入渠道构成</div>
                    <PieDataChart :chartData="revenueChartData" />
                </div>
                <div class="data-detail-item">
                    <div class="chart-caption">支出渠道构成</div>
                    <PieDataChart :chartData="payChartData" />
                </div>
            </div>
        </el-dialog>
    </section>
</template>

<script setup lang="ts">
    import { onMounted, ref } from 'vue';
    import { useRouter } from 'vue-router';
    import { Service } from '@/api/services/Service';
    import dayjs from 'dayjs';
    import PieDataChart from './Chart/PieDataChart.vue';
    import TransferTable from './component/TransferTable.vue';

    interface Channel {
        channelCode: string;
        channelName: string;
    };

    const tradeType = ref('RECHARGE');
    const channelList = ref<Channel[]>([]);
    const channelMap = ref<any>({});
    const time = ref('');
    const router = useRouter();
    const reconciliationLoading = ref(false);
    const reconciliationDialogVisible = ref<boolean>(false);
    const tradeTableData = ref<any[]>([]);
    const timeRange = ref('');
    const tradeTypeList = ref([
        {
            name: '充值',
            value: 'RECHARGE'
        },
        {
            name: '转账',
            value: 'TRADE'
        },
        {
            name: '提现',
            value: 'WITHDRAW'
        },
    ]);
    
    const payChartData = ref<any[]>([]);
    const revenueChartData = ref<any[]>([]);
    const totalData = ref({pay: '0.00', revenue: '0.00'});

    onMounted(() => {
        getTransferData();
        getChannelData();
        getReconciliationData();
    });

    const getTransferData = async () => {
        let params: any = {
            startTime: timeRange.value.length ? dayjs(timeRange.value[0]).format('YYYY-MM-DD HH:mm:ss') : '',
            endTime: timeRange.value.length ? dayjs(timeRange.value[1]).format('YYYY-MM-DD HH:mm:ss') : '',
            tradeType: tradeType.value
        }
        let res = await Service.getMyTradeRecordsUsingGet(params.endTime, params.startTime, params.tradeType);
        if (res.code === 0) {
            tradeTableData.value = res.data as any[];
        }
    }

    const getChannelData = async () => {
        let res = await Service.getSupportTradeChannelUsingGet();
        if (res.code === 0) {
            channelList.value = (res.data as Channel[]);
            channelList.value.forEach(item => {
                channelMap.value[item.channelCode] = item.channelName;
            })
        }
    }

    const showReconciliationResult = () => {
        reconciliationDialogVisible.value = true;
    }

    const getReconciliationData = async () => {
        if (reconciliationLoading.value) return;
        reconciliationLoading.value = true;
        try {
            const res = await Service.getTradeDataBoardUsingGet();
            if (res.code !== 0) return;
            payChartData.value = res.data.payList || [];
            revenueChartData.value = res.data.revenueList || [];
            totalData.value = {
                pay: res.data.totalExpense || '0.00',
                revenue: res.data.totalIncome || '0.00'
            };
            time.value = res.data.refreshedAt ? dayjs(res.data.refreshedAt).format('YYYY-MM-DD HH:mm:ss') : '';
        } catch {
            // The shared interceptor displays errors; retain the previous successful snapshot.
        } finally {
            reconciliationLoading.value = false;
        }
    }
</script>
<style lang="scss" scoped>
.transfer-data {
    .reconciliation-header {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        gap: 8px;
        .reconciliation-hint { flex-basis: 100%; font-size: 14px; color: var(--el-text-color-secondary); }
        .time {
            margin-left: 8px;
            color: #999;
            font-weight: 600;
        }
    }
    .search {
        margin-top: 16px
    }

    .reconciliation-dialog-header {
        display: flex;
        justify-content: space-around;
        div {
            font-weight: 600;
            font-size: 16px;
        }
    }
    
    .reconciliation-dialog-content {
        display: flex;
        gap: 16px;
        .data-detail-item {
            width: calc(50% - 8px);
            min-width: 0;
        }
        .chart-caption { text-align: center; margin-bottom: 8px; }
    }
    @media (max-width: 640px) {
        .reconciliation-dialog-content { flex-direction: column; }
        .reconciliation-dialog-content .data-detail-item { width: 100%; }
    }
}
</style>
