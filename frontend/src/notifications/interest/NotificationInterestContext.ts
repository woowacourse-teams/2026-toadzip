import { createContext, useContext } from 'react'
import type { NotificationEventSource, NotificationTarget } from './notificationInterestRepository'

export interface Selection { readonly target: NotificationTarget; readonly source: NotificationEventSource }
export const InterestContext = createContext<{
  readonly userId: string | null
  readonly updating?: boolean
  readonly blocked: boolean
  /** 지역 알림 범위를 바꿀 수 없는지. 다른 지역의 범위를 저장하는 동안에는 이어서 바꿀 수 있다. */
  readonly scopeBlocked: boolean
  readonly clearingAll: boolean
  readonly batchError: string
  readonly setFeedbackContainer?: (element: HTMLElement | null) => void
  readonly clearAll: (trigger: HTMLButtonElement, selection?: readonly NotificationTarget[]) => void
  readonly mode: 'loading' | 'guest' | 'member' | 'error'
  /** 상태 조회 실패 뒤 알림 버튼을 눌러 다시 불러오는 중인지 */
  readonly retrying: boolean
  readonly requested: ReadonlyMap<string, boolean>
  readonly targets: readonly NotificationTarget[]
  readonly resetSession: () => void
  readonly refreshStatus: () => void
  readonly request: (selection: Selection, trigger: HTMLButtonElement) => void
  /** 받고 있는 지역 알림을 내 조건에 맞는 공고만으로 좁히거나 모든 새 공고로 넓힌다. 저장하는 중이면 끝난 뒤 차례로 저장한다. */
  readonly changeEligibleOnly: (target: NotificationTarget, eligibleOnly: boolean, trigger: HTMLButtonElement) => void
  readonly expose: (selection: Selection) => void
} | null>(null)

export function useNotificationInterests() { return useContext(InterestContext) }
