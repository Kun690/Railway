<template>
    <section class="ai-bank-account-page">
        <div class="account-core-box" :class="{ 'rail-panel': railwayMode }">
            <header v-if="railwayMode" class="profile-heading">
                <RailAvatar :name="userStore.userInfo.nickname" :logo="userStore.userInfo.logo" />
                <h1>个人资料</h1>
            </header>
            <el-form :model="form" label-width="auto" style="max-width: 600px">
                <el-form-item v-if="!railwayMode" label="系统卡号">
                    <span class="account-txt">{{ form.cardId }}</span>
                </el-form-item>
                <el-form-item v-if="!railwayMode && !isEdit" label="账户余额">
                    <span class="account-txt">{{ form.balance }}</span>
                </el-form-item>
                <el-form-item label="邮箱">
                    <el-input v-if="isEdit" v-model="form.email" class="account-ipt" size="large"></el-input>
                    <span v-else class="account-txt">{{ form.email || (railwayMode ? '未设置' : '') }}</span>
                </el-form-item>
                <el-form-item label="性别">
                    <el-select v-if="isEdit" v-model="form.gender" placeholder="请选择性别" class="account-ipt">
                        <el-option label="男" :value="1" />
                        <el-option label="女" :value="0" />
                    </el-select>
                    <span v-else class="account-txt">{{ form.gender === 1 ? '男' : form.gender === 0 ? '女' : '未设置' }}</span>
                </el-form-item>
                <el-form-item label="昵称">
                    <el-input v-if="isEdit" v-model="form.nickname" class="account-ipt" size="large"></el-input>
                    <span v-else class="account-txt">{{ form.nickname }}</span>
                </el-form-item>
                <el-form-item label="学校">
                    <el-input v-if="isEdit" v-model="form.schoolName" class="account-ipt" size="large"></el-input>
                    <span v-else class="account-txt">{{ form.schoolName || (railwayMode ? '未设置' : '') }}</span>
                </el-form-item>
                <el-form-item v-if="!railwayMode" label="头像">
                    <el-avatar :src="resolveAvatar(userStore.userInfo.logo)" :size="72" />
                </el-form-item>
            </el-form>
            <el-button :style="railwayMode ? {} : {marginLeft:'68px'}" :loading="saving" type="primary" @click="edit">
                {{ isEdit ? '保存' : '编辑' }}
            </el-button>
            <el-button v-if="isEdit" style="margin-left: 8px;" type="primary" @click="cancelEdit">取消编辑</el-button>
            <el-button v-else @click="router.push('/change-password')">修改密码</el-button>
        </div>
    </section>
</template>

<script setup lang="ts">
    import RailAvatar from '@/components/Layout/RailAvatar.vue'
    import { railwayMode } from '@/railwayMode'
    import { reactive, ref, watch } from 'vue';
    import { Service } from '@/api/services/Service';
    import { ElMessage } from 'element-plus';
    import { useUserStore } from '@/stores/user';
    import { resolveAvatar } from '@/utils/avatar';
    import router from '@/router';

    const userStore = useUserStore();

    const form = reactive({
        balance: '',
        cardId: '',
        email: '',
        gender: undefined as number | undefined,
        nickname: '',
        schoolName: ''
    });

    const isEdit = ref<boolean>(false);
    const saving = ref(false);

    const updateData = () => {
        const { userInfo } = userStore;
        form.balance = userInfo.balance || '';
        form.cardId = userInfo.cardId || '';
        form.email = userInfo.email || '';
        form.gender = userInfo.gender ?? undefined;
        form.nickname = userInfo.nickname || '';
        form.schoolName = userInfo.schoolName || '';
    }

    watch(() => userStore.userInfo, () => {
        if (!isEdit.value) updateData();
    }, { immediate: true, deep: true });

    const cancelEdit = () => {
        updateData();
        isEdit.value = false;
    };

    const edit = async () => {
        if (!isEdit.value) {
            isEdit.value = true
        } else {
            if (saving.value) return;
            const nickname = form.nickname.trim();
            if (!nickname) {
                ElMessage.warning('昵称不能为空');
                return;
            }
            saving.value = true;
            const session = userStore.sessionRevision;
            try {
                const res = await Service.updateUserInfoUsingPost({
                    nickname,
                    schoolName: form.schoolName.trim(),
                    email: form.email.trim(),
                    gender: form.gender
                });
                if (res.code === 0 && session === userStore.sessionRevision) {
                    userStore.userInfo = res.data;
                    isEdit.value = false;
                    updateData();
                    ElMessage.success('编辑成功');
                }
            } catch {
                // 统一响应拦截器负责提示网络错误。
            } finally {
                saving.value = false;
            }
        }
    }
</script>
<style lang="scss" scoped>
.ai-bank-account-page {
    display: flex;
    justify-content: center;
    align-items: center;
    height: 100%;
    width: 100%;
    .account-core-box {
        width: 500px;
        padding-bottom: 120px;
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
        .account-ipt {}
        .account-txt {
            color: #000;
        }
        :deep(.el-card__body) {
            padding: 32px 56px;
            width: 560px;
        }
        .account-btn {
            width: 100%;
            font-size: 14px;
        }
        .account-action {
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
