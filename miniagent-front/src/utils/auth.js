const TOKEN_KEY = 'ragent_token'
const USER_KEY = 'ragent_user'

/** 角色比较统一小写，兼容历史数据里可能存成大写的情况。 */
export function isAdminRole(role) {
  return String(role || '').trim().toLowerCase() === 'admin'
}

export const tokenStore = {
  getToken() {
    return localStorage.getItem(TOKEN_KEY)
  },

  setToken(token) {
    localStorage.setItem(TOKEN_KEY, token)
  },

  getUser() {
    const raw = localStorage.getItem(USER_KEY)
    if (!raw) return null
    try {
      return JSON.parse(raw)
    } catch {
      return null
    }
  },

  setUser(user) {
    localStorage.setItem(USER_KEY, JSON.stringify(user))
  },

  clear() {
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  },

  isLoggedIn() {
    return !!this.getToken()
  }
}