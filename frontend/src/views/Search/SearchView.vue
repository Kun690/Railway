<template>
    <section class="ai-bank-search-page" :class="{ 'rail-panel': scope }">
        <form v-if="scope" class="rail-search-form" @submit.prevent="railKeyword=input.trim(); searchRevision++">
            <label>关键词 <input v-model="input" maxlength="100" placeholder="姓名、案例标题或交接单号" /></label>
            <el-button native-type="submit" type="primary">搜索</el-button>
        </form>
        <el-tabs v-model="currentTab" class="search-tabs" @tab-change="changeTab">
            <el-tab-pane :label="scope ? '人员档案' : '用户'" name="user">
                <UserCard v-if="!scope && accountList.length" :accountList="accountList"></UserCard>
                <el-card v-else-if="!scope">
                    <div style="text-align: center;">
                        暂无数据
                    </div>
                </el-card>
            </el-tab-pane>
            <el-tab-pane :label="scope ? '案例' : '社区内容'" name="community">
                <FeedList v-if="!scope && feedList.length" :feedList="feedList"></FeedList>
                <el-card v-else-if="!scope">
                    <div style="text-align: center;">
                        暂无数据
                    </div>
                </el-card>
            </el-tab-pane>
            <el-tab-pane :label="scope ? '物资流水' : '交易记录'" name="record">
                <TransferTable v-if="!scope" :tradeTableData="tradeTableData"></TransferTable>
            </el-tab-pane>
        </el-tabs>
        <RailSearch v-if="scope" :scope="scope" :category="categories[currentTab]" :query="railKeyword" :revision="searchRevision" />
    </section>
</template>

<script setup lang="ts">
    import RailSearch from '../Rail/RailSearch.vue'
    import type { RailScope } from '@/api/rail'
    import { onMounted, ref, watch } from 'vue';
    import router from '@/router';
    import { Service } from '@/api/services/Service';
    import UserCard from '@/views/Transfer/component/UserCard.vue';
    import TransferTable from '@/views/Transfer/component/TransferTable.vue';
    import type { IUserInfo } from '@/stores/types/user.type';
    import FeedList from '@/views/Community/component/FeedList.vue';

    const props = defineProps<{ scope?: RailScope }>()
    const input = ref(''), railKeyword = ref(''), searchRevision = ref(0)
    const categories: Record<string,string> = { user:'people', community:'cases', record:'movements' }

    enum TabCode {
        user = 2,
        community = 1,
        record = 3
    }

    const tabCodeMap: any = {
        user: 2,
        community: 1,
        record: 3
    }

    const currentTab = ref('user');

    const accountList = ref<IUserInfo[]>([]);
    const tradeTableData = ref<any[]>([]);
    const feedList = ref<any[]>([]);
    const currentCode = ref(2);

    watch(
        () => router.currentRoute.value.query,
        () => {
            getSearchData(currentCode.value);
        },
        {deep: true}
    )

    onMounted(() => {
        getSearchData();
    })

    const getSearchData = async (searchCode: number = 2) => {
        if (props.scope) return;
        const keyword: string = router.currentRoute.value.query.keyword as string;
        let res = await Service.searchAllUsingGet(keyword, 1, 10, searchCode)
        if (res.code === 0) {
            if (searchCode === TabCode.user) {
                accountList.value = res.data.result;
            } else if(searchCode === TabCode.record) {
                tradeTableData.value = res.data.result;
            } else if (searchCode === TabCode.community) {
                feedList.value = res.data.result;
            }
        }
    }

    const changeTab = (name: any) => {
        getSearchData(tabCodeMap[name]);
        currentCode.value = tabCodeMap[name];
    }

</script>
<style lang="scss" scoped>
.rail-search-form { display:flex; align-items:center; gap:12px; }
.rail-search-form input { padding:7px 12px; }
.ai-bank-search-page {
    height: 100%;
    width: 100%;
    .search-tabs {
        height: 100%;
        :deep(.el-tabs__content) {
            height: calc(100% - 55px);
            .el-tab-pane {
                height: 100%;
            }
        }
    }
}
</style>
