import { useEffect, useState, useSyncExternalStore } from 'react'

// 서버 로그인은 마지막 요청에서 일정 시간이 지나면 풀린다. 관리자 API 응답으로 마지막 요청 시각과 풀림을 알아낸다.
export type AdminSessionActivity = { activeAt: number | null; expired: boolean }

let activity: AdminSessionActivity = { activeAt: null, expired: false }
const listeners = new Set<() => void>()
let otherTabs: BroadcastChannel | null = null

/**
 * 로그인은 탭끼리 함께 쓰므로 다른 탭에서 쓰거나 다시 로그인한 것도 반영한다.
 * 파일을 읽을 때 열면 빌드에서 HTML을 미리 만드는 Node 프로세스가 끝나지 않아, 브라우저에서 처음 쓸 때 연다.
 */
function connectOtherTabs() {
  if (otherTabs === null && typeof BroadcastChannel !== 'undefined') {
    otherTabs = new BroadcastChannel('toadzip-admin-session')
    otherTabs.addEventListener('message', (event: MessageEvent<AdminSessionActivity>) => apply(event.data))
  }
  return otherTabs
}

function apply(next: AdminSessionActivity) {
  // 먼저 보낸 요청이 늦게 끝나도 마지막 요청 시각은 뒤로 가지 않는다.
  activity = next.expired ? next : { ...next, activeAt: Math.max(next.activeAt ?? 0, activity.activeAt ?? 0) }
  listeners.forEach(listener => listener())
}

function record(next: AdminSessionActivity) {
  apply(next)
  connectOtherTabs()?.postMessage(next)
}

/** 관리자 API는 모두 이 함수로 부른다. 응답은 fetch와 같다. */
export async function adminFetch(url: string, init?: RequestInit): Promise<Response> {
  const requestedAt = Date.now()
  const response = await fetch(url, init)
  if (response.status === 401) record({ activeAt: null, expired: true })
  // CSRF 토큰은 로그인이 풀려도 받을 수 있고 로그아웃은 로그인을 끝내므로, 로그인이 살아 있다는 근거가 아니다.
  else if (response.ok && !/\/api\/admin\/auth\/(csrf|logout)$/.test(url)) record({ activeAt: requestedAt, expired: false })
  return response
}

function subscribe(listener: () => void) {
  connectOtherTabs()
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

/** 로그인이 풀리기까지 남은 초. 풀렸으면 0, 서버가 유지 시간을 알려 주지 않으면 null이다. */
export function useAdminSessionRemaining(timeoutSeconds: number | undefined) {
  const current = useSyncExternalStore(subscribe, () => activity)
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 1000)
    return () => window.clearInterval(timer)
  }, [])
  let remaining: number | null = null
  if (current.expired) remaining = 0
  else if (timeoutSeconds && timeoutSeconds > 0 && current.activeAt !== null) {
    const idleSeconds = Math.max(0, now - current.activeAt) / 1000
    remaining = Math.max(0, Math.ceil(timeoutSeconds - idleSeconds))
  }
  return { remaining, activity: current }
}
