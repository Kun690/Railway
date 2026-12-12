<template>
    <div class="right-hot-community">
        <el-card shadow="never">
            <div class="header">
                <h2 class="label">{{ railwayMode ? '热门案例' : '热门社区' }}</h2>
                <span class="range-caption">{{ rangeLabel }}</span>
            </div>
            <div class="range-tabs" role="group" aria-label="热帖榜单范围">
                <button
                    v-for="option in rangeOptions"
                    :key="option.value"
                    type="button"
                    class="range-button"
                    :class="{ active: selectedRange === option.value }"
                    :aria-pressed="selectedRange === option.value"
                    @click="changeRange(option.value)"
                >
                    {{ option.label }}
                </button>
            </div>
            <div v-if="loading" class="loading-list" aria-label="正在加载热帖">
                <el-skeleton :rows="4" animated />
            </div>
            <div v-else-if="loadFailed" class="error-state" role="status">
                <span>热帖加载失败</span>
                <button type="button" class="retry-button" @click="getHotList">重新加载</button>
            </div>
            <div v-else-if="hotList.length" class="hot-list" aria-live="polite">
                <div v-for="(hotItem, index) in hotList" :key="hotItem.id" class="hot-item">
                    <span class="rank" :class="{ top: (hotItem.rank ?? index + 1) <= 3 }">
                        {{ hotItem.rank ?? index + 1 }}
                    </span>
                    <span class="title" :title="hotItem.title">{{ hotItem.title }}</span>
                    <span class="score" :aria-label="`热度 ${formatScore(hotItem.heatScore)}`">
                        {{ formatScore(hotItem.heatScore) }}
                    </span>
                </div>
            </div>
            <el-empty v-else :image-size="56" description="暂无热帖" />
        </el-card>
    </div>
</template>

<script setup lang="ts">
    import { computed, ref, onMounted } from 'vue';
    import { railwayMode } from '@/railwayMode';
    import { hotCases } from '@/api/community';
    import { Service } from '@/api/services/Service';

    type HotRange = 'daily' | 'weekly';
    type HotPost = {
        id?: string;
        title?: string;
        rank?: number;
        heatScore?: number;
    };

    const rangeOptions: Array<{ label: string; value: HotRange }> = [
        { label: '日榜', value: 'daily' },
        { label: '周榜', value: 'weekly' },
    ];
    const selectedRange = ref<HotRange>('daily');
    const hotList = ref<HotPost[]>([]);
    const loading = ref(false);
    const loadFailed = ref(false);
    const rangeLabel = computed(() => selectedRange.value === 'daily' ? '今日热度' : '本周热度');
    let requestSerial = 0;

    onMounted(() => {
        getHotList();
    });

    const getHotList = async () => {
        const serial = ++requestSerial;
        loading.value = true;
        loadFailed.value = false;
        try {
            const res = railwayMode ? await hotCases(selectedRange.value) : await Service.hotListUsingGet(selectedRange.value, 10);
            if (serial === requestSerial) {
                hotList.value = res.code === 0 ? (res.data?.result || []) : [];
            }
        } catch {
            if (serial === requestSerial) {
                hotList.value = [];
                loadFailed.value = true;
            }
        } finally {
            if (serial === requestSerial) {
                loading.value = false;
            }
        }
    };

    const changeRange = (range: HotRange) => {
        if (range === selectedRange.value) return;
        selectedRange.value = range;
        getHotList();
    };

    const formatScore = (score?: number) => Number(score || 0).toFixed(1);
</script>
<style lang="scss" scoped>
.right-hot-community {
    width: 270px;
    margin-left: 24px;
    --hot-text: var(--el-text-color-primary);
    --hot-muted: var(--el-text-color-secondary);
    --hot-border: var(--el-border-color-lighter);
    --hot-accent: var(--el-color-primary);

    .header {
        display: flex;
        align-items: baseline;
        justify-content: space-between;
        gap: 12px;
    }
    .label {
        color: var(--hot-text);
        font-size: 18px;
        font-weight: 600;
        line-height: 1.5;
        margin: 0;
    }
    .range-caption {
        color: var(--hot-muted);
        font-size: 12px;
    }
    .range-tabs {
        display: grid;
        grid-template-columns: repeat(2, 1fr);
        gap: 8px;
        margin: 14px 0 12px;
    }
    .range-button {
        min-height: 44px;
        border: 1px solid var(--hot-border);
        border-radius: 8px;
        background: var(--el-fill-color-blank);
        color: var(--hot-muted);
        cursor: pointer;
        font: inherit;
        touch-action: manipulation;
        transition: border-color 180ms ease, background-color 180ms ease, color 180ms ease;

        &:hover {
            border-color: var(--hot-accent);
        }
        &:focus-visible {
            border-color: var(--hot-accent);
            box-shadow: 0 0 0 2px var(--el-color-primary-light-5);
            outline: none;
        }
        &:active {
            background: var(--el-fill-color-light);
        }
        &.active {
            border-color: var(--hot-accent);
            background: var(--el-color-primary-light-9);
            color: var(--hot-accent);
            font-weight: 600;
        }
    }
    .loading-list {
        min-height: 172px;
    }
    .error-state {
        display: grid;
        justify-items: center;
        gap: 12px;
        min-height: 172px;
        align-content: center;
        color: var(--hot-muted);
    }
    .retry-button {
        min-height: 44px;
        padding: 0 20px;
        border: 1px solid var(--hot-accent);
        border-radius: 8px;
        background: var(--el-fill-color-blank);
        color: var(--hot-accent);
        cursor: pointer;
        font: inherit;
        touch-action: manipulation;

        &:focus-visible {
            box-shadow: 0 0 0 2px var(--el-color-primary-light-5);
            outline: none;
        }
        &:active {
            background: var(--el-color-primary-light-9);
        }
    }
    .hot-list {
        .hot-item {
            display: grid;
            grid-template-columns: 28px minmax(0, 1fr) auto;
            align-items: center;
            gap: 8px;
            min-height: 40px;
            color: var(--hot-text);
            font-weight: 400;
            border-bottom: 1px solid var(--hot-border);

            &:last-child {
                border-bottom: 0;
            }
        }
        .rank {
            color: var(--hot-muted);
            font-variant-numeric: tabular-nums;
            text-align: center;

            &.top {
                color: var(--hot-accent);
                font-weight: 700;
            }
        }
        .title {
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
        }
        .score {
            color: var(--hot-muted);
            font-size: 12px;
            font-variant-numeric: tabular-nums;
        }
    }
}

@media (max-width: 900px) {
    .right-hot-community {
        width: 100%;
        margin: 20px 0 0;
    }
}

@media (prefers-reduced-motion: reduce) {
    .range-button {
        transition: none;
    }
}
</style>
