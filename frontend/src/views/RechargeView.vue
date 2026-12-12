<template>
    <section class="ai-bank-recharge-page">
        <div class="recharge-core-box">
            <el-alert
                class="demo-payment-notice"
                title="演示功能：充值和提现仅修改系统内的模拟余额，不发生真实微信或支付宝资金交易。"
                type="warning"
                show-icon
                :closable="false"
            />
            <el-form label-width="auto" style="max-width: 600px">
                <el-form-item label="账户余额">
                    <span>{{ userStore.userInfo.balance }}</span>
                </el-form-item>
                <el-form-item label="交易金额">
                    <el-input v-model="amount" class="recharge-ipt" size="large"></el-input>
                </el-form-item>
            </el-form>
            <div class="recharge-actions">
                <el-button type="success" :loading="submitting" @click="toPay('WEI_CHAT_PAY')">模拟微信充值</el-button>
                <el-button type="primary" :loading="submitting" @click="toPay('ALI_PAY')">模拟支付宝充值</el-button>
                <el-button type="success" :loading="submitting" @click="getCash('WEI_CHAT_PAY')">模拟微信提现</el-button>
                <el-button type="primary" :loading="submitting" @click="getCash('ALI_PAY')">模拟支付宝提现</el-button>
            </div>
        </div>
    </section>
</template>

<script setup lang="ts">
    import { ref } from 'vue';
    import { useUserStore } from '@/stores/user';
    import { Service } from '@/api/services/Service';
    import { ElMessage } from 'element-plus';

    const userStore = useUserStore();

    const amount = ref('');
    const uniqueToken = ref('');
    const submitting = ref(false);

    const validateAmount = () => {
        const valid = /^(?:0|[1-9]\d{0,15})(?:\.\d{1,2})?$/.test(amount.value)
            && Number(amount.value) > 0;
        if (!valid) {
            ElMessage.warning('请输入大于 0 且最多两位小数的金额');
        }
        return valid;
    }

    const toPay = async (channelCode: string) => {
        if (submitting.value || !validateAmount()) return;
        const session = userStore.sessionRevision;
        submitting.value = true;
        try {
            let tokenRes = await Service.getTradingTokenUsingGet();

            if (tokenRes.code === 0 && session === userStore.sessionRevision) {
                uniqueToken.value = tokenRes.data as string;
                const params = {
                    uniqueToken: uniqueToken.value,
                    channelCode,
                    amount: amount.value,
                }
                let res = await Service.doRechargeUsingPost(params);
                if (res.code === 0 && session === userStore.sessionRevision) {
                    ElMessage.success('充值成功！');
                    userStore.userInfo.balance = res.data.balance;
                    amount.value = '';
                }
            }
        } finally {
            submitting.value = false;
        }
    }

    const getCash = async (channelCode: string) => {
        if (submitting.value || !validateAmount()) return;
        const session = userStore.sessionRevision;
        submitting.value = true;
        try {
            let tokenRes = await Service.getTradingTokenUsingGet();

            if (tokenRes.code === 0 && session === userStore.sessionRevision) {
                uniqueToken.value = tokenRes.data as string;
                const params = {
                    uniqueToken: uniqueToken.value,
                    channelCode,
                    amount: amount.value,
                }
                let res = await Service.doWithdrawUsingPost(params);
                if (res.code === 0 && session === userStore.sessionRevision) {
                    ElMessage.success('提现成功！');
                    userStore.userInfo.balance = res.data.balance;
                    amount.value = '';
                }
            }
        } finally {
            submitting.value = false;
        }
    }
</script>
<style lang="scss" scoped>
.ai-bank-recharge-page {
    display: flex;
    justify-content: center;
    align-items: center;
    height: 100%;
    width: 100%;
    .recharge-core-box {
        width: 500px;
        padding-bottom: 120px;
        .demo-payment-notice {
            margin-bottom: 20px;
        }
        .recharge-actions {
            display: grid;
            grid-template-columns: repeat(2, minmax(0, 1fr));
            gap: 8px;
            margin-left: 68px;
            .el-button {
                margin-left: 0;
            }
        }
        .title {
            font-size: 28px;
            font-weight: 500;
            color: var(--el-color-primary);
            text-align: center;
            margin-bottom: 24px;
        }
        .label {
            font-size: 22px;
            font-weight: 600;
            text-align: center;
        }
        :deep(.el-card__body) {
            padding: 32px 56px;
            width: 560px;
        }
        .recharge-btn {
            width: 100%;
            font-size: 14px;
        }
        .recharge-action {
            text-align: center;

            margin-top: 24px;
        }
        .privacy-agreement {
            margin-left: 110px;
        }
        .phone-code {
            display: flex;
            align-items: end;
            .el-button {
                margin-left: 16px;
            }
        }
    }
}
</style>
