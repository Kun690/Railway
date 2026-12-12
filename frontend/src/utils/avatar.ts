import defaultAvatar from '@/assets/default-avatar.svg'

// 只识别旧模板默认头像的固定资源身份，不屏蔽其他用户的同站自定义头像。
const legacyDefaultHost = 'foruda.gitee.com'
const legacyDefaultPathPrefix = '/avatar/1715497260032278568/11772551_'

export function resolveAvatar(logo?: string | null): string {
  const value = logo?.trim()
  if (!value) return defaultAvatar
  try {
    const url = new URL(value, 'http://avatar.local')
    if (url.hostname === legacyDefaultHost && url.pathname.startsWith(legacyDefaultPathPrefix)) {
      return defaultAvatar
    }
  } catch {
    // 非标准自定义路径仍交给图片组件处理；不写回用户资料。
  }
  return value
}
