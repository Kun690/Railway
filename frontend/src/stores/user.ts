import { defineStore } from 'pinia'
import { Service } from '@/api/services/Service'
import type { IUserInfo } from './types/user.type'
import router from '@/router'

export const useUserStore = defineStore('user', {
  state: () => {
    return {
      userInfo: {} as IUserInfo,
      sessionRevision: 0
    }
  },
  getters: {},
  actions: {
    beginSessionTransition() {
      // 登录/注册开始就隔离旧请求，避免初始化的迟到 999 打断新登录。
      return ++this.sessionRevision
    },

    setUserInfo(info: IUserInfo) {
      this.sessionRevision++
      this.userInfo = info
    },

    resetSession() {
      this.sessionRevision++
      this.userInfo = {} as IUserInfo
    },

    // 获取用户数据
    async getUserData() {
      const revision = this.sessionRevision
      try {
        const res = await Service.updateUserInfoUsingGet1()
        if (revision !== this.sessionRevision) return
        if (res.code === 0) this.userInfo = res.data as IUserInfo
        else if (res.code === 999) this.resetSession()
      } catch {
        // 网络失败不等于已退出；统一拦截器提示，保留状态供重试。
      }
    },

    // 退出登录
    async logOut() {
      const revision = this.sessionRevision
      try {
        const res = await Service.logoutUsingPost()
        if (revision !== this.sessionRevision) return
        if (res.code === 0 || res.code === 999) {
          this.resetSession()
          await router.replace('/login')
        }
      } catch {
        // 退出未确认时不伪造登出成功；统一拦截器负责错误提示。
      }
    }
  }
})
