<template>
    <div class="transfer-account-list">
        <el-card v-for="(account, index) in props.accountList" :key="index" class="transfer-account-item">
            <div class="user">
                <el-avatar :src="resolveAvatar(account.logo)" :size="50" />
                <div class="name">
                    {{ account.nickname+'|' }}
                    {{ account.schoolName ? account.schoolName+'|' : '' }}
                    {{ account.id ? '用户ID'+account.id : '' }}
                </div>
            </div>
            <el-button
                type="primary"
                size="large"
                :disabled="account.id === userStore.userInfo.id"
                @click="payToUser(account)"
            >{{ account.id === userStore.userInfo.id ? '本人账号' : '转账' }}</el-button>
        </el-card>
    </div>
    <el-dialog
        v-model="payDialogVisible"
        width="500"
        :before-close="closeDialog"
        center
        :show-close="false"
    >
        <template #title>
            <el-avatar :src="resolveAvatar(selectedPayee?.logo)" :size="50" />
            <div class="name">收款人：{{ selectedPayee?.nickname || '未命名用户' }}</div>
            <div class="payee-detail">用户 ID {{ selectedPayee?.id }} · {{ maskedPayeeAccount }}</div>
        </template>

        <div class="transfer-dialog-content">
            <div class="balance-txt">
                我的账户余额：{{ userStore.userInfo.balance }}
            </div>
            <el-input v-model="transferData.amount" class="transfer-input" placeholder="请输入金额"></el-input>
            <el-input v-model="transferData.remark" class="transfer-input" placeholder="请输入备注"></el-input>
        </div>
        
        <template #footer>
            <div class="dialog-footer">
                <el-button type="success" :loading="submitting" @click="confirmPay">确认转账</el-button>
            </div>
        </template>
    </el-dialog>
</template>

<script setup lang="ts">
    import { computed, reactive, ref } from 'vue';
    import { Service } from '@/api/services/Service';
    import { useUserStore } from '@/stores/user';
    import { resolveAvatar } from '@/utils/avatar';
    import type { IUserInfo } from '@/stores/types/user.type';
    import { ElMessage, ElMessageBox } from 'element-plus';

    const userStore = useUserStore();
    const props = defineProps<{
        accountList: IUserInfo[]
    }>();

    const payDialogVisible = ref<boolean>(false);
    const submitting = ref(false);
    const selectedPayee = ref<IUserInfo | null>(null);
    const maskedPayeeAccount = computed(() => {
        const cardId = selectedPayee.value?.cardId;
        return cardId ? `收款账号尾号 ${cardId.slice(-4)}` : '收款账号未设置';
    });

    const transferData = reactive({
        amount: '',
        payAccount: '',
        payeeAccount: '',
        payeeUserId: 0,
        remark: '',
        tradeChannelCode: 'PALM_BANK_PAY',
        uniqueToken: '',
    })

    const confirmPay = async () => {
        const validAmount = /^(?:0|[1-9]\d{0,15})(?:\.\d{1,2})?$/.test(transferData.amount)
            && Number(transferData.amount) > 0;
        if (!validAmount) {
            ElMessage.warning('请输入大于 0 且最多两位小数的金额');
            return;
        }
        if (!selectedPayee.value || !selectedPayee.value.cardId) {
            ElMessage.warning('请先选择有效的收款人');
            return;
        }
        if (submitting.value) return;
        try {
            await ElMessageBox.confirm(
                `确认向 ${selectedPayee.value.nickname || '未命名用户'}（${maskedPayeeAccount.value}）转账 ${transferData.amount} 元？`,
                '核对转账信息',
                { type: 'warning', confirmButtonText: '确认转账', cancelButtonText: '取消' }
            );
        } catch {
            return;
        }
        submitting.value = true;
        try {
            let res = await Service.doTradingUsingPost(transferData as any);
            if (res.code === 0) {
                ElMessage.success('转账成功');
                await userStore.getUserData();
                closeDialog();
            }
        } finally {
            submitting.value = false;
        }
    }

    const payToUser = async (account: IUserInfo) => {
        if (account.id === userStore.userInfo.id) {
            ElMessage.warning('不能向本人账号转账');
            return;
        }
        if (!account.cardId || !userStore.userInfo.cardId) {
            ElMessage.warning('付款人或收款人卡号未设置');
            return;
        }
        let res = await Service.getTradingTokenUsingGet();
        if (res.code === 0) {
            transferData.uniqueToken = res.data || '';
            selectedPayee.value = account;
            payDialogVisible.value = true;
            transferData.payeeAccount = account.cardId;
            transferData.payeeUserId = account.id;
            transferData.payAccount = userStore.userInfo.cardId || '';
        }
    }

    const closeDialog = () => {
        payDialogVisible.value = false;
        transferData.amount = '';
        transferData.remark = '';
        transferData.uniqueToken = '';
        transferData.payeeAccount = '';
        transferData.payeeUserId = 0;
        transferData.payAccount = '';
        selectedPayee.value = null;
    }
</script>
<style lang="scss" scoped>
.transfer-account-list {
    margin-top: 24px;
    .transfer-account-item {
        padding: 12px 24px;
        margin-bottom: 4px;
        :deep(.el-card__body) {
            padding: 0;
            display: flex;
            justify-content: space-between;
            .user {
                display: flex;
                align-items: center;
                .name {
                    margin-left: 20px
                }
            }
        }
    }
}
.transfer-dialog-content {
    display: flex;
    flex-direction: column;
    align-items: center;
    .balance-txt {
        margin-bottom: 8px;
        font-size: 14px;
        font-weight: 600;
    }
    .transfer-input {
        width: 200px;
        margin-bottom: 8px;
    }
}
.payee-detail {
    color: var(--el-text-color-secondary);
    font-size: 13px;
    margin-top: 4px;
}
</style>
