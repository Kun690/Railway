<template>
    <section class="change-password-page">
        <div class="change-password-box">
            <h2>修改密码</h2>
            <p v-if="railwayMode && userStore.userInfo.id">修改后，其他设备需要使用新密码重新登录。</p>
            <p v-else>请先登录，并输入当前密码。</p>
            <p>{{ NEW_PASSWORD_HINT }}</p>
            <el-form :model="form" :label-position="railwayMode ? 'top' : 'right'" label-width="90px">
                <el-form-item label="当前密码">
                    <el-input v-model="form.currentPassword" type="password" show-password autocomplete="current-password" />
                </el-form-item>
                <el-form-item label="新密码">
                    <el-input v-model="form.newPassword" type="password" show-password autocomplete="new-password" />
                </el-form-item>
                <el-form-item label="确认密码">
                    <el-input v-model="form.confirmPassword" type="password" show-password autocomplete="new-password" />
                </el-form-item>
                <el-form-item>
                    <el-button type="primary" @click="submit">保存新密码</el-button>
                    <el-button @click="router.push('/account')">取消</el-button>
                </el-form-item>
            </el-form>
        </div>
    </section>
</template>

<script setup lang="ts">
import { reactive } from 'vue';
import { ElMessage } from 'element-plus';
import { Service } from '@/api/services/Service';
import router from '@/router';
import { getNewPasswordError, NEW_PASSWORD_HINT } from '@/utils/password';
import { railwayMode } from '@/railwayMode';
import { useUserStore } from '@/stores/user';

const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' });
const userStore = useUserStore();

const submit = async () => {
    if (!form.currentPassword) {
        ElMessage.warning('请输入当前密码');
        return;
    }
    const passwordError = getNewPasswordError(form.newPassword);
    if (passwordError) {
        ElMessage.warning(passwordError);
        return;
    }
    if (form.newPassword !== form.confirmPassword) {
        ElMessage.warning('两次输入的新密码不一致');
        return;
    }
    const session = userStore.sessionRevision;
    const res = await Service.updatePasswordUsingPost({
        currentPassword: form.currentPassword,
        newPassword: form.newPassword
    });
    if (res.code === 0 && session === userStore.sessionRevision) {
        // 后端已轮换登录令牌，旧令牌的迟到鉴权失败不能清掉新会话。
        userStore.setUserInfo(userStore.userInfo);
        ElMessage.success('密码修改成功');
        router.push('/account');
    }
};
</script>

<style lang="scss" scoped>
.change-password-page {
    display: flex;
    justify-content: center;
    align-items: center;
    width: 100%;
    height: 100%;
}
.change-password-box {
    width: min(500px, 90vw);
    h2 { text-align: center; }
    p { color: var(--el-text-color-secondary); text-align: center; margin-bottom: 24px; }
}
</style>
