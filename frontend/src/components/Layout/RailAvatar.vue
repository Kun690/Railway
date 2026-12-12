<template>
  <img v-if="src && !failed" class="rail-avatar" :src="src" alt="" @error="failed=true" />
  <span v-else class="rail-avatar" aria-hidden="true">{{ (name || '用户').slice(0,1) }}</span>
</template>
<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { resolveAvatar } from '@/utils/avatar'
const props = defineProps<{ name?: string | null; logo?: string | null }>()
const failed = ref(false)
const src = computed(() => {
  const avatar = resolveAvatar(props.logo)
  return avatar === resolveAvatar('') ? '' : avatar
})
watch(src, () => { failed.value = false })
</script>
<style scoped>
.rail-avatar {
  display: grid; place-items: center; width: 36px; height: 36px; flex: none; object-fit: cover;
  border-radius: 50%; color: #007369; background: #daf3ec; font-size: 16px; font-weight: 650;
}
</style>
