<template>
  <div class="rail-app">
    <main v-if="isAuth" class="rail-auth">
      <div class="auth-landscape">
        <div class="rail-brand">
          <img :src="mark" alt="" /><span>铁路施工协同工作台</span>
        </div>
      </div>
      <div class="auth-form"><RouterView /></div>
    </main>
    <div v-else class="rail-shell" :class="{ compact, 'nav-open': menuOpen }" @keydown.esc="closeMenu">
      <button v-if="menuOpen" class="rail-shade" aria-label="关闭导航" @click="closeMenu"></button>
      <aside id="rail-menu" class="rail-sidebar">
        <RouterLink to="/rail" class="rail-brand" @click="closeMenu" aria-label="铁路施工协同工作台">
          <img :src="mark" alt="" /><span>铁路协同<small>施工现场管理系统</small></span>
        </RouterLink>
        <nav aria-label="工作台导航" v-if="user.userInfo.id">
          <div v-for="group in groups" :key="group.name" class="rail-group">
            <p>{{ group.name }}</p>
            <el-menu :default-active="route.path" router @select="closeMenu">
              <el-menu-item v-for="item in group.items" :key="item.path" :index="item.path"
                :title="item.label" :aria-label="item.label">
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.label }}</span>
              </el-menu-item>
            </el-menu>
          </div>
        </nav>
        <RouterLink v-else to="/login" class="nav-login">登录工作台</RouterLink>
        <div class="rail-track" aria-hidden="true">
          <svg viewBox="0 0 232 156" fill="none">
            <g stroke="currentColor">
              <path v-for="n in 18" :key="n" :transform="'translate(0 '+n*5+')'"
                d="M-20 30C38 31 46 98 103 66S163 -19 265 16" />
            </g>
          </svg>
        </div>
      </aside>
      <div class="rail-workspace" :inert="menuOpen">
        <header class="rail-top">
          <button class="rail-icon wide-toggle" :aria-label="compact ? '展开导航' : '收起导航'" aria-controls="rail-menu"
            :aria-expanded="!compact" @click="compact=!compact">
            <el-icon><Expand v-if="compact"/><Fold v-else/></el-icon>
          </button>
          <button class="rail-icon mobile-toggle" ref="toggle" aria-label="打开导航" aria-controls="rail-menu"
            :aria-expanded="menuOpen" @click="openMenu"><el-icon><Menu /></el-icon></button>
          <span class="mobile-brand">铁路协同</span>
          <div class="rail-crumb"><span>协同工作台</span><el-icon><ArrowRight /></el-icon><b>{{ currentLabel }}</b></div>
          <div class="rail-top-tools">
            <span class="rail-day"><el-icon><Calendar /></el-icon>{{ today }}</span>
            <RouterLink class="rail-icon" to="/search" aria-label="项目搜索" title="项目搜索"><el-icon><Search /></el-icon></RouterLink>
            <el-dropdown v-if="user.userInfo.id" class="header-account-dropdown" popper-class="rail-profile-menu">
              <button class="header-account-info" aria-label="账户菜单">
                <RailAvatar :logo="user.userInfo.logo" :name="user.userInfo.nickname" />
                <span class="name" @click="router.push('/account')">{{ user.userInfo.nickname }}</span>
                <el-icon><ArrowDown /></el-icon>
              </button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item :icon="User" @click="router.push('/account')">个人资料</el-dropdown-item>
                  <el-dropdown-item :icon="Lock" @click="router.push('/change-password')">修改密码</el-dropdown-item>
                  <el-dropdown-item divided :icon="SwitchButton" @click="user.logOut()">退出</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
            <RouterLink v-else to="/login">登录</RouterLink>
          </div>
        </header>
        <main class="ai-bank-main-content rail-content" ref="main"><RouterView /></main>
      </div>
    </div>
  </div>
</template>
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ArrowRight, Box, Calendar, ChatDotRound, Collection, Expand, Fold, Lock,
  Menu, Postcard, Reading, Search, SwitchButton, User } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import RailAvatar from './RailAvatar.vue'
import mark from '@/assets/rail-mark.svg'
import '@/assets/railway.scss'

const router = useRouter()
const route = useRoute()
const user = useUserStore()
const isAuth = computed(() => route.path === '/login' || route.path === '/register')
const groups = [
  { name: '现场管理', items: [
    { path: '/rail', label: '人员名册', icon: Postcard },
    { path: '/transfer', label: '物资台账', icon: Box },
    { path: '/benefit', label: '培训与办公配额', icon: Reading }
  ] },
  { name: '协作与知识', items: [
    { path: '/community', label: '案例交流', icon: Collection },
    { path: '/search', label: '项目搜索', icon: Search },
    { path: '/project', label: '问答与日报', icon: ChatDotRound }
  ] },
  { name: '账户', items: [
    { path: '/account', label: '个人资料', icon: User },
    { path: '/change-password', label: '修改密码', icon: Lock }
  ] }
]
const currentLabel = computed(() => groups.flatMap(group => group.items).find(item => item.path === route.path)?.label)
const compact = ref(false)
const menuOpen = ref(false)
const main = ref<HTMLElement>()
const toggle = ref<HTMLButtonElement>()
function openMenu() {
  menuOpen.value = true
  nextTick(() => document.querySelector<HTMLElement>('#rail-menu a')?.focus())
}
const desktop = window.matchMedia('(min-width: 961px)')
function closeMenu() {
  if (menuOpen.value) {
    menuOpen.value = false
    nextTick(() => toggle.value?.focus())
  }
}
watch(() => route.path, () => {
  menuOpen.value = false
  if (main.value) main.value.scrollTop = 0
})
const dateFormat = new Intl.DateTimeFormat('zh-CN', { timeZone:'Asia/Shanghai', dateStyle:'full' })
const today = ref(dateFormat.format(new Date()))
let timer: ReturnType<typeof setInterval>
onMounted(() => {
  desktop.addEventListener('change', closeMenu)
  timer = setInterval(() => { today.value = dateFormat.format(new Date()) }, 60000)
})
onBeforeUnmount(() => {
  desktop.removeEventListener('change', closeMenu)
  clearInterval(timer)
})
</script>
