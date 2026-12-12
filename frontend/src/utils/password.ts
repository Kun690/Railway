/** 仅用于注册/设置新密码；旧密码登录不套用新规则，避免锁住兼容账号。 */
export const NEW_PASSWORD_HINT = '密码至少 8 位，UTF-8 编码不超过 72 字节（常用汉字通常占 3 字节）'

export function getNewPasswordError(password: string): string | null {
  if (password.length < 8) return '密码不能低于8位数'
  if (new TextEncoder().encode(password).length > 72) return '密码的 UTF-8 编码不能超过72字节'
  return null
}
