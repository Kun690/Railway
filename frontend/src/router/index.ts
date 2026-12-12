import { createRouter, createWebHistory } from 'vue-router'
import { railwayMode } from '@/railwayMode'
import LoginView from '@/views/LoginView.vue'
import RegisterView from '@/views/RegisterView.vue'
import ChangePasswordView from '@/views/ChangePasswordView.vue'
import AccountView from '@/views/AccountView.vue'
import RechargeView from '@/views/RechargeView.vue'
import TransferView from '@/views/Transfer/TransferView.vue'
import ReportView from '@/views/Report/ReportView.vue'
import CommunityView from '@/views/Community/CommunityView.vue'
import SearchView from '@/views/Search/SearchView.vue'
import SseView from '@/views/Sse/SseView.vue'
import BenefitView from '@/views/BenefitView.vue'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/',
      name: 'Home',
      redirect: railwayMode ? '/rail' : '/account'
    },
    {
      path: '/login',
      name: 'Login',
      component: LoginView
    },
    {
      path: '/register',
      name: 'Register',
      component: RegisterView
    },
    {
      path: '/change-password',
      name: 'ChangePassword',
      component: ChangePasswordView
    },
    {
      path: '/account',
      name: 'Account',
      component: AccountView,
      meta: {
        aside: true
      }
    },
    {
      path: '/recharge',
      name: 'Recharge',
      component: RechargeView,
      meta: {
        aside: true
      }
    },
    {
      path: '/transfer',
      name: 'Transfer',
      component: TransferView
    },
    {
      path: '/report',
      name: 'Report',
      component: ReportView
    },
    {
      path: '/community',
      name: 'Community',
      component: railwayMode ? () => import('@/views/Rail/RailRosterView.vue') : CommunityView,
      props: railwayMode ? { area: 'community' } : false
    },
    {
      path: '/search',
      name: 'Search',
      component: railwayMode ? () => import('@/views/Rail/RailRosterView.vue') : SearchView,
      props: railwayMode ? { area: 'search' } : false
    },
    {
      path: '/project',
      name: 'project',
      component: railwayMode ? () => import('@/views/Rail/RailRosterView.vue') : SseView,
      props: railwayMode ? { area: 'ai' } : false
    },
    {
      path: '/benefit',
      name: 'Benefit',
      component: railwayMode ? () => import('@/views/Rail/RailRosterView.vue') : BenefitView,
      props: railwayMode ? { trainingMode: true } : false
    }
  ]
})

if (railwayMode) {
  router.addRoute({ path: '/rail', name: 'Rail', component: () => import('@/views/Rail/RailRosterView.vue') })
  const shared = new Set(['Rail', 'Community', 'Search', 'project', 'Transfer', 'Benefit', 'Login', 'Register', 'Account', 'ChangePassword'])
  router.beforeEach(to => shared.has(String(to.name)) || '/rail')
}

export default router
