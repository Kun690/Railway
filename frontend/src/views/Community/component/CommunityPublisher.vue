<template>
    <el-card shadow="never">
        <h2 v-if="scope" class="publish-title">发布案例</h2>
        <div class="community-publisher">
            <el-input v-model="title" class="title" placeholder="标题"></el-input>

            <el-input
                v-model="content"
                class="content"
                placeholder="内容"
                type="textarea"
                resize="none"
                rows="4"
            ></el-input>
        </div>
        
        <div class="bottom-action">
            <div v-if="scope" class="case-options">
                <label><input type="checkbox" v-model="sectionOnly" />仅本标段</label>
                <label>关联培训 <select v-model="activityId"><option :value="undefined">无</option><option v-for="a in activities" :key="a.id" :value="a.id">{{ a.activityName }}</option></select></label>
                <label>关联资料 <select v-model="resourceId"><option :value="undefined">无</option><option v-for="r in resources" :key="r.id" :value="r.id">{{ r.filename }}</option></select></label>
            </div>
            <div v-else>
                <span>#话题</span>
                <span>#打卡</span>
            </div>
            <el-button type="primary" @click="submit">发布</el-button>
        </div>
    </el-card>
</template>

<script setup lang="ts">
    import { ref, onMounted, onBeforeUnmount } from 'vue';
    import { publishCase } from '@/api/community'
    import type { RailScope } from '@/api/rail'
    import { trainingGet, trainingUrl, type TrainingActivity, type TrainingResource } from '@/api/training'
    const props = defineProps<{ scope?: RailScope }>()
    const activities = ref<TrainingActivity[]>([]), resources = ref<TrainingResource[]>([])
    const sectionOnly = ref(false), activityId = ref<number>(), resourceId = ref<number>()
    const request = new AbortController()
    onBeforeUnmount(() => request.abort())
    onMounted(async () => {
        if (!props.scope) return
        const path = trainingUrl(props.scope)
        try {
            const [classes, files] = await Promise.all([
                trainingGet<TrainingActivity[]>(path+'/activities',request.signal), trainingGet<TrainingResource[]>(path+'/resources',request.signal)])
            activities.value = classes.filter(a => a.kind !== 'OFFICE')
            resources.value = files
        } catch { if (!request.signal.aborted) ElMessage.error('关联资料加载失败') }
    })
    import { Service } from '@/api/services/Service';
    import { ElMessage } from 'element-plus';

    const emit = defineEmits(['submit']);
    const title = ref('');
    const content = ref('');

    const submit = async () => {
        let params = {
            title: title.value,
            content: content.value,
            richContent: content.value,
        }

        let res = props.scope ? await publishCase({...params,sectionId:sectionOnly.value ? props.scope.sectionId : null,
            resourceId:resourceId.value,activityId:activityId.value}) : await Service.createOneUsingPost(params);
        if (request.signal.aborted) return;
        if (res.code !== 0) ElMessage.error(res.msg || '发布失败');
        if (res.code === 0) {
            ElMessage({
                message: '发布成功',
                type: 'success',
                plain: true,
            });
            emit('submit');
            title.value = '';
            resourceId.value = activityId.value = undefined;
            content.value = '';
        }
    }
</script>
<style lang="scss" scoped>
.el-card {
    border: none;
    .community-publisher {
        background-color: rgba(248, 248, 248, 1);
        padding: 4px;
        margin-bottom: 8px;
        border-radius: 4px;
        .title {
            :deep(.el-input__wrapper) {
                box-shadow: none;
                border-bottom: 1px solid rgba(240,240,240,1);
                background-color: transparent;
            }
            
        }
        .content {
            :deep(.el-textarea__inner) {
                box-shadow: none;
                background-color: transparent;
            }
        }
    }
    .bottom-action {
        display: flex;
        justify-content: space-between;
    }
}
.case-options { display:flex; gap:12px; flex-wrap:wrap; align-items:center; }
</style>
