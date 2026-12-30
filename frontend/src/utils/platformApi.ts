import { isDemoMode } from './assetUrl'
import { demoFetch } from './demoMock'

export type PlatformRole = 'admin' | 'scene_operator' | 'commander' | 'viewer'
export type AccountSummary = { username: string; role: PlatformRole; createdAt: string }
type Session = { username: string; role: PlatformRole }

export function platformFetch(url: string, options: RequestInit = {}) {
  if (isDemoMode && /^\/api(\/|\?|$)/.test(url)) {
    return demoFetch(url, options)
  }
  const headers = new Headers(options.headers)
  if (options.method && !['GET', 'HEAD'].includes(options.method.toUpperCase())) {
    headers.set('X-Satellite-Request', '1')
  }
  return window.fetch(url, { ...options, headers, credentials: 'same-origin' })
}

export async function platformJson<T>(url: string, options: RequestInit = {}): Promise<T> {
  const response = await platformFetch(url, options)
  if (!response.ok) {
    const result = await response.json().catch(() => ({}))
    const errors: Record<number, string> = {
      400: '请求数据无效，请检查填写内容。',
      401: '登录未通过或已过期。',
      403: '当前账号没有操作权限。',
      404: '未找到所请求的数据。',
      409: '数据已存在或已被更新，请刷新后重试。',
      413: '文件超过允许大小。',
    }
    throw new Error(result.message || errors[response.status] || `后端请求失败（${response.status}）`)
  }
  if (response.status === 204 || response.status === 205) return undefined as T
  const text = await response.text()
  return text.trim() ? JSON.parse(text) as T : undefined as T
}

export function rememberSession(session: Session | null) {
  if (session) {
    localStorage.setItem('satellite_login', 'true')
    localStorage.setItem('satellite_username', session.username)
    localStorage.setItem('satellite_role', session.role)
  } else {
    for (const name of ['satellite_login', 'satellite_username', 'satellite_role']) localStorage.removeItem(name)
  }
}

export async function readSession(): Promise<Session | null> {
  const response = await platformFetch('/api/auth/session', { cache: 'no-store', signal: AbortSignal.timeout(6000) })
  if (!response.ok) {
    rememberSession(null)
    return null
  }
  const session = await response.json() as Session
  rememberSession(session)
  return session
}

export async function login(username: string, password: string) {
  const session = await platformJson<Session>('/api/auth/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username, password }),
  })
  rememberSession(session)
}

export async function logout() {
  await platformJson('/api/auth/logout', { method: 'POST' })
  rememberSession(null)
}

export const listAccounts = () => platformJson<AccountSummary[]>('/api/auth/accounts', { cache: 'no-store' })

export const createAccount = (username: string, password: string, role: PlatformRole) =>
  platformJson<void>('/api/auth/accounts', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password, role }),
  })

export const updateAccountRole = (username: string, role: PlatformRole) =>
  platformJson<void>(`/api/auth/accounts/${encodeURIComponent(username)}/role`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ role }),
  })

export const resetAccountPassword = (username: string, password: string) =>
  platformJson<void>(`/api/auth/accounts/${encodeURIComponent(username)}/password`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ password }),
  })

export const deleteAccount = (username: string) =>
  platformJson<void>(`/api/auth/accounts/${encodeURIComponent(username)}`, { method: 'DELETE' })

export const telemetrySocketUrl = () => `${location.protocol === 'https:' ? 'wss:' : 'ws:'}//${location.host}/ws/telemetry`
