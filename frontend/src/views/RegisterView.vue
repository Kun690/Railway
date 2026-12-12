<template>
    <section class="ai-bank-register-page">
        <div class="register-core-box">
            <div class="title">{{ railwayMode ? '注册账号' : 'AI云账户系统' }}</div>
            <p class="password-hint">{{ NEW_PASSWORD_HINT }}</p>
            <el-form :model="form" :label-position="railwayMode ? 'top' : 'right'" label-width="auto" style="max-width: 600px">
                <el-form-item label="手机号（必填）">
                    <el-input v-model="form.phone" class="register-ipt" size="large" placeholder="请输入手机号">
                        <template #prefix>
                            <el-icon :size="20">
                                <User />
                            </el-icon>
                        </template>
                    </el-input>
                </el-form-item>
                <el-form-item label="密码">
                    <el-input v-model="form.password" class="register-ipt" size="large" show-password placeholder="请输入密码">
                        <template #prefix>
                            <el-icon :size="20">
                                <Lock />
                            </el-icon>
                        </template>
                    </el-input>
                </el-form-item>
                <el-form-item label="确认密码">
                    <el-input v-model="form.confirmPwd" class="register-ipt" size="large" show-password placeholder="请再次输入密码">
                        <template #prefix>
                            <el-icon :size="20">
                                <Lock />
                            </el-icon>
                        </template>
                    </el-input>
                </el-form-item>
                <el-form-item>
                    <div class="privacy-agreement">
                        <el-checkbox v-model="form.privacy" value="Online activities" name="type">
                            同意隐私协议
                        </el-checkbox>
                    </div>
                </el-form-item>
            </el-form>
            <el-button :style="railwayMode ? {} : { marginLeft: '110px' }" type="primary" @click="submit">注册提交</el-button>
            <div v-if="railwayMode" class="login-action">已有账号？<RouterLink to="/login">返回登录</RouterLink></div>
        </div>
    </section>
</template>

<script setup lang="ts">
    import { reactive } from 'vue';
    import { User, Lock } from '@element-plus/icons-vue';
    import { Service } from '@/api/services/Service';
    import { ElMessage } from 'element-plus';
    import { useUserStore } from '@/stores/user';
    import { railwayMode } from '@/railwayMode'
    import router from '@/router';
    import { getNewPasswordError, NEW_PASSWORD_HINT } from '@/utils/password';

    const userStore = useUserStore();

    const  form = reactive({
        phone: '',
        password: '',
        privacy: false,
        confirmPwd: ''
    });

    const submit = async () => {
        if (!/^1\d{10}$/.test(form.phone)) {
            ElMessage.warning('请输入正确的手机号');
            return;
        }
        const passwordError = getNewPasswordError(form.password);
        if (passwordError) {
            ElMessage.warning(passwordError);
            return;
        }
        if (form.confirmPwd !== form.password) {
            ElMessage({
                message: '密码输入不一致！',
                type: 'warning',
                plain: true,
            });
            return;
        }
        if (!form.privacy) {
            ElMessage({
                message: '请同意隐私协议',
                type: 'warning',
                plain: true,
            });
            return;
        }
        const session = userStore.beginSessionTransition();
        let res = await Service.registerUsingPost({ phone: form.phone, password: form.password });
        if (res.code === 0 && session === userStore.sessionRevision) {
            userStore.setUserInfo(res.data);
            ElMessage({
                message: '注册成功，已自动登录',
                type: 'success',
                plain: true,
            });
            await router.replace(railwayMode ? '/rail' : '/account');
        }
    }

</script>
<style lang="scss" scoped>
.ai-bank-register-page {
    display: flex;
    justify-content: center;
    align-items: center;
    height: 100%;
    width: 100%;
    .register-core-box {
        width: 500px;
        padding-bottom: 120px;
        .title {
            font-size: 28px;
            font-weight: 500;
            color: var(--el-color-primary);
            text-align: center;
            margin-bottom: 24px;
        }
        .password-hint { color: var(--el-text-color-secondary); font-size: 14px; }
        .label {
            font-size: 22px;
            font-weight: 600;
            text-align: center;
        }
        .register-ipt {
            :deep(.el-input__wrapper) {
                box-shadow: none;
                border-bottom: 1px solid var(--el-border-color);
                border-radius: 0;
            }
        }
        :deep(.el-card__body) {
            padding: 32px 56px;
            width: 560px;
        }
        .register-btn {
            width: 100%;
            font-size: 14px;
        }
        .register-action {
            text-align: center;
            margin-top: 24px;
        }
        .privacy-agreement {
            margin-left: 110px;
        }
    }
}
</style>
