import { getApiBaseUrl } from '../../api/apiBaseUrl'
import { adminFetch } from './adminSessionActivity'
export type AdminSession = {
  loginIdentifier: string
  role: 'ADMIN'
  /** 마지막 요청 뒤 로그인이 유지되는 초. 이 값을 주지 않는 이전 서버에서는 남은 시간을 보이지 않는다. */
  sessionTimeoutSeconds?: number
}

type CsrfToken = {
  token: string
  headerName: string
}

type ApiErrorBody = {
  message?: string
}

const apiBaseUrl = getApiBaseUrl()

export class AdminApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.status = status
    this.name = 'AdminApiError'
  }
}

export async function getCurrentAdmin(signal?: AbortSignal): Promise<AdminSession> {
  return request<AdminSession>('/api/admin/auth/me', { signal })
}

export async function logoutAdmin(): Promise<void> {
  const csrfToken = await requestCsrfToken()
  await request<void>('/api/admin/auth/logout', {
    method: 'POST',
    headers: {
      [csrfToken.headerName]: csrfToken.token,
    },
  })
}

async function requestCsrfToken(): Promise<CsrfToken> {
  return request<CsrfToken>('/api/admin/auth/csrf')
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await adminFetch(`${apiBaseUrl}${path}`, {
    ...init,
    credentials: 'include',
  })

  if (!response.ok) {
    throw new AdminApiError(response.status, await errorMessage(response))
  }
  if (response.status === 204) {
    return undefined as T
  }
  return response.json() as Promise<T>
}

async function errorMessage(response: Response): Promise<string> {
  const body = (await response.json().catch(() => null)) as ApiErrorBody | null
  if (body?.message) {
    return body.message
  }
  return '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.'
}
