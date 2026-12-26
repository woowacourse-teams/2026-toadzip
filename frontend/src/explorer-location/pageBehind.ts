import type { Location } from 'react-router'
import { explorerPagePath } from './detailLocation'

/** 보던 화면을 남겨 둔 채 위에 여는 화면(의견 보내기, 모바일 로그인)으로 갈 때 함께 넘긴다. */
export function keepBehind(location: Location) {
  return { pageBehind: location }
}

/** 알림 보관함에서 연 공고를 닫으면 돌아갈, 보관함이 열린 주소. `index`는 그 주소의 방문 기록 번호다. */
export interface InboxReturn { readonly to: string; readonly index: number | null }

export function inboxReturn(state: unknown): InboxReturn | null {
  if (!state || typeof state !== 'object' || !('inboxReturn' in state)) return null
  const value = state.inboxReturn as Partial<InboxReturn> | null
  return typeof value?.to === 'string' && value.to.startsWith('/') && !value.to.startsWith('//') ? { to: value.to, index: value.index ?? null } : null
}

/** 목록이나 지도에서 다른 상세를 열었으면 보관함에서 시작한 길을 벗어난 것이다. */
export function clearInboxReturn(state: unknown): unknown {
  if (!state || typeof state !== 'object' || Array.isArray(state) || !('inboxReturn' in state)) return state
  const next: Record<string, unknown> = { ...state }
  delete next.inboxReturn
  return next
}

export function pageBehind(state: unknown): Location | null {
  if (!state || typeof state !== 'object' || !('pageBehind' in state)) return null
  const value = state.pageBehind
  if (!value || typeof value !== 'object') return null
  const candidate = value as Partial<Location>
  if (typeof candidate.pathname !== 'string' || !/^\/(explore|mypage(?:\/(?:account|bookmarks|notifications|conditions))?|notifications)$/.test(explorerPagePath(candidate.pathname))
    || typeof candidate.search !== 'string' || typeof candidate.hash !== 'string' || typeof candidate.key !== 'string') return null
  return candidate as Location
}
