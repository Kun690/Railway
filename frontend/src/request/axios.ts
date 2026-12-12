import router from '@/router'
import axios from 'axios'
import { ElMessage } from 'element-plus'
import { getActivePinia } from 'pinia'
import { useUserStore } from '@/stores/user'

declare module 'axios' {
  interface AxiosRequestConfig {
    palmSessionRevision?: number
  }
}

function handleSessionExpired(config?: { palmSessionRevision?: number; url?: string }) {
  if (!getActivePinia()) return
  const user = useUserStore()
  // 旧账号的迟到鉴权失败不能清空新登录账号。
  if (config?.palmSessionRevision !== undefined && config.palmSessionRevision !== user.sessionRevision) return
  // 登录和注册页初始化时，新访客查询本人资料会正常返回未登录。
  if (!user.userInfo.id && config?.url?.endsWith('/user/info/me') &&
      ['Login', 'Register'].includes(String(router.currentRoute.value.name))) return
  user.resetSession()
  ElMessage({ message: '未登录', type: 'warning', plain: true })
  void router.replace('/login')
}

axios.defaults.withCredentials = true

// 添加请求拦截器
axios.interceptors.request.use(
  function (config) {
    // 在发送请求之前做些什么
    if (getActivePinia()) config.palmSessionRevision = useUserStore().sessionRevision
    return config
  },
  function (error) {
    // 对请求错误做些什么
    return Promise.reject(error)
  }
)

// 添加响应拦截器
axios.interceptors.response.use(
  function (response) {
    const { code, msg } = response.data
    if (code === 999) {
      handleSessionExpired(response.config)
    } else if (code !== 0) {
      ElMessage({
        message: msg,
        type: 'error',
        plain: true
      })
    }

    // 2xx 范围内的状态码都会触发该函数。
    // 对响应数据做点什么
    return response
  },
  function (error) {
    if (axios.isCancel(error)) return Promise.reject(error)
    // 超出 2xx 范围的状态码都会触发该函数。
    if (error?.response?.status === 401) {
      handleSessionExpired(error.config)
      return Promise.reject(error)
    }
    // 对响应错误做点什么
    ElMessage({
      message: error?.response?.data?.msg || '网络异常，请稍后重试',
      type: 'error',
      plain: true
    })
    return Promise.reject(error)
  }
)
