import { createPortal } from 'react-dom'
import { analyticsCollectionAllowed, consentStore } from '../../privacy/consentStore'
import { usePrivacyNotices } from '../../privacy/usePrivacy'
import { captureProductEvent, prepareNotificationCompletion, setProductAuthState, setReplaySensitive } from '../../analytics/productAnalytics'
import { type KeyboardEvent, type ReactNode, useCallback, useContext, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { notificationInterestRepository, NotificationRequestError, type NotificationEventSource, type NotificationEventType, type NotificationInterestEvent, type NotificationInterestRepository, type NotificationInterestResult, type NotificationTarget } from './notificationInterestRepository'
import { getCurrentUser } from '../../user/auth/api'
import { UserSessionControl } from '../../user/auth/UserSessionControl'
import { LoginModal } from '../../user/auth/LoginModal'
import { buttonClassName } from '../../design-system/components/buttonClassName'
import { Icon } from '../../design-system/components/Icon'
import { findRegionBoundaryName } from '../../housing/regionBoundaryCatalog'
import { shortRegionName } from '../../housing/regionLabel'
import styles from './NotificationInterest.module.css'

import { InterestContext, type Selection } from './NotificationInterestContext'
import { UndecidedExcluded } from './UndecidedExcluded'
import { Button } from '../../design-system/components/Button'
import { closeDialog, showDialog } from '../../design-system/exitMotion'
import { useConditions } from '../../user/conditions/ConditionsContext'

interface Action extends Selection {
  readonly event: NotificationInterestEvent
  readonly authState: 'member'
  readonly pageName: 'explorer' | 'notification_settings'
  readonly completeAnalytics?: ReturnType<typeof prepareNotificationCompletion>
  /** 이미 받고 있는 알림의 범위만 바꾸는 요청이면 바꾸기 전 범위. 신청 완료로 세지 않는다. */
  readonly previousScope?: boolean
}

/** 저장할 차례를 기다리는 지역 알림 범위 */
interface WaitingScope {
  readonly target: NotificationTarget
  readonly previousScope: boolean
}

/** 해제한 줄이 사라지면 다음 줄의 종이 같은 자리로 올라온다. 이 시간 안에 또 누른 것은 다음 알림의 해제로 받지 않는다. */
const REPEATED_CANCEL_MS = 600

function rescopes(action: Action) { return action.previousScope !== undefined }

function captureCompletion(action: Action, result: NotificationInterestResult | void) {
  const properties = { target_type: action.target.type, target_id: action.target.id,
    source: action.source, notification_action_id: action.event.eventId }
  if (result?.outcome === 'ACTIVATED' && action.event.eventType === 'CONFIRMED') {
    action.completeAnalytics?.({
      ...properties, completion_source: action.event.eventType, server_event_id: result.eventId,
      occurred_at: result.occurredAt,
    }, { dedupeKey: `notification-completed:${result.eventId}`, authState: action.authState, pageName: action.pageName })
  }
  if (result?.outcome === 'CANCELLED' && action.event.eventType === 'CANCELLED') {
    captureProductEvent('notification_cancel_completed', { ...properties, server_event_id: result.eventId },
      { dedupeKey: `notification-cancelled:${result.eventId}`, authState: action.authState, pageName: action.pageName })
  }
}

function captureFailure(action: Action) {
  if (rescopes(action)) return
  captureProductEvent(action.event.eventType === 'CANCELLED' ? 'notification_cancel_failed' : 'notification_preregistration_failed',
    { target_type: action.target.type, target_id: action.target.id, source: action.source,
      notification_action_id: action.event.eventId, failure_reason: 'request_failed' },
    { authState: action.authState, pageName: action.pageName })
}

function isApplied(action: Action, result: NotificationInterestResult | void) {
  if (!result?.currentTarget || result.settingsRevision === undefined) return false
  return action.event.eventType === 'CANCELLED'
    ? result.outcome === 'CANCELLED' || result.outcome === 'UNCHANGED'
    : result.outcome === 'ACTIVATED' || result.outcome === 'UPDATED' || result.outcome === 'ALREADY_ACTIVE'
}

/** 받고 있던 대상은 목록의 제자리에서 바꾸고, 새 대상은 끝에 넣는다. */
function withTarget(targets: readonly NotificationTarget[], target: NotificationTarget) {
  const key = requestedKey(target)
  return targets.some(item => requestedKey(item) === key)
    ? targets.map(item => requestedKey(item) === key ? { ...item, ...target } : item)
    : [...targets, target]
}

export function NotificationInterestSessionControl({ presentation }: { readonly presentation?: 'default' | 'rail' }) {
  const context = useContext(InterestContext)
  return <UserSessionControl onLogout={context?.resetSession} presentation={presentation}
    memberId={context?.userId} sessionOverride={context?.mode === 'member' ? 'signed-in' : context?.mode}
    onSessionRetry={context?.refreshStatus} />
}

function requestedKey(target: Pick<NotificationTarget, 'type' | 'id'>) { return `${target.type}:${target.id}` }
function readStorage(kind: 'localStorage' | 'sessionStorage', key: string) {
  try { return window[kind].getItem(key) } catch { return null }
}
function writeStorage(kind: 'localStorage' | 'sessionStorage', key: string, value: string) {
  try { window[kind].setItem(key, value) } catch { /* Memory state remains available. */ }
}

export function NotificationInterestProvider({ children, repository = notificationInterestRepository, loadUser = getCurrentUser }: {
  readonly children: ReactNode
  readonly repository?: NotificationInterestRepository
  readonly loadUser?: typeof getCurrentUser
}) {
  const { notices } = usePrivacyNotices()
  const noticeVersion = notices.find(notice => notice.key === 'NOTIFICATION_NOTICE')?.version
  const memberId = useRef<string | undefined>(undefined)
  const [userId, setUserId] = useState<string | null>(null)
  const revision = useRef(0)
  const [selection, setSelection] = useState<Selection | null>(null)
  const session = useRef<string | null>(null)
  const [dialog, setDialog] = useState<'confirm' | 'completed' | 'login' | null>(null)
  const [busy, setBusy] = useState(false)
  const [clearingAll, setClearingAll] = useState(false)
  const [batchError, setBatchError] = useState('')
  const batchRetries = useRef(new Map<string, NotificationInterestEvent>())
  const [failed, setFailed] = useState<(Action & { readonly reloadRequired?: boolean }) | null>(null)
  const [message, setMessage] = useState('')
  const [feedbackContainer, setFeedbackContainer] = useState<HTMLElement | null>(null)
  const [targets, setTargets] = useState<readonly NotificationTarget[]>([])
  const [mode, setMode] = useState<'loading' | 'guest' | 'member' | 'error'>('loading')
  const inFlight = useRef(false)
  const [rescoping, setRescoping] = useState(false)
  const waitingScopes = useRef(new Map<string, WaitingScope>())
  const lastCancel = useRef({ key: '', at: 0 })
  const batchInFlight = useRef(false)
  const batchController = useRef<AbortController | null>(null)
  const requestVersion = useRef(0)
  const statusRequest = useRef<{ version: number; preserveBatchRetries: boolean; promise: Promise<boolean> } | null>(null)
  const trigger = useRef<HTMLButtonElement | null>(null)
  const restoreFocus = useRef(false)
  const exposed = useRef(new Set<string>())
  const requested = useMemo(() => new Map(targets.map((target) => [requestedKey(target), true])), [targets])

  const reconcileStatus = useCallback((preserveBatchRetries = false): Promise<boolean> => {
    if (inFlight.current) return Promise.resolve(false)
    if (statusRequest.current?.version === requestVersion.current
      && statusRequest.current.preserveBatchRetries === preserveBatchRetries) return statusRequest.current.promise
    const version = ++requestVersion.current
    const response = repository.loadStatus
      ? repository.loadStatus()
      : loadUser().then((user) => ({ guest: !user, userId: user ? String(user.id) : undefined, settingsRevision: 0, targets: [] }))
    const request = response.then((status) => {
      if (version !== requestVersion.current) return false
      const member = status && !status.guest
      const nextMemberId = status?.userId
      if (memberId.current !== nextMemberId) {
        if (memberId.current !== undefined) { consentStore.transition(); void consentStore.refresh() }
        setDialog(null); setFailed(null); setSelection(null)
      }
      memberId.current = nextMemberId
      setUserId(nextMemberId ?? null)
      revision.current = status?.settingsRevision ?? 0
      // Automatic reconciliation preserves only unanswered writes for targets
      // still active on the server. A completed UNKNOWN command needs a new ID.
      if (preserveBatchRetries && member) {
        const active = new Set(status.targets.map((target) => `${target.targetType}:${target.targetId}`))
        for (const key of batchRetries.current.keys()) {
          if (!active.has(key)) batchRetries.current.delete(key)
        }
      } else {
        batchRetries.current.clear()
      }
      setBatchError(batchRetries.current.size > 0
        ? `${batchRetries.current.size}개 설정을 해제하지 못했어요. 전체 해제를 눌러 다시 시도해 주세요.` : '')
      setMode(member ? 'member' : 'guest')
      setProductAuthState(member ? 'member' : 'guest')
      setTargets(member ? status.targets.map((target) => ({
        type: target.targetType, id: target.targetId,
        status: target.status, applicationStartDate: target.applicationStartDate, applicationEndDate: target.applicationEndDate,
        eligibleOnly: target.eligibleOnly,
        name: (target.targetType === 'REGION' ? findRegionBoundaryName(target.targetId) : target.targetName)
          ?? `${{ REGION: '지역', COMPLEX: '단지', ANNOUNCEMENT: '공고' }[target.targetType]} ${target.targetId}`,
      })) : [])
      if (!member) { setDialog(null); setFailed(null); setMessage('') }
      return true
    }).catch(() => {
      if (version === requestVersion.current) { setUserId(null); setMode('error'); setTargets([]); setProductAuthState('unknown') }
      return false
    }).finally(() => {
      if (statusRequest.current?.version === version) statusRequest.current = null
    })
    statusRequest.current = { version, preserveBatchRetries, promise: request }
    return request
  }, [loadUser, repository])
  const refreshStatus = useCallback(() => { void reconcileStatus() }, [reconcileStatus])
  // 상태를 못 불러온 채 알림 받기를 누르면 먼저 다시 불러오고, 성공하면 누른 요청을 이어서 처리한다.
  const [retrying, setRetrying] = useState(false)
  const pendingRequest = useRef<{ readonly selection: Selection; readonly button: HTMLButtonElement } | null>(null)

  const resetSession = useCallback(() => {
    memberId.current = undefined
    setUserId(null)
    requestVersion.current++
    inFlight.current = false
    batchInFlight.current = false
    batchController.current?.abort()
    batchController.current = null
    restoreFocus.current = false
    batchRetries.current.clear()
    waitingScopes.current.clear()
    setClearingAll(false); setBatchError('')
    setRescoping(false)
    setBusy(false); setFailed(null); setDialog(null); setMessage(''); setTargets([]); setMode('loading')
    setProductAuthState('unknown')
    refreshStatus()
  }, [refreshStatus])

  useEffect(() => {
    const version = requestVersion
    const interruptBatch = () => {
      if (!batchInFlight.current) return
      version.current++
      batchInFlight.current = false
      batchController.current?.abort()
      batchController.current = null
      inFlight.current = false
      batchRetries.current.clear()
      setBusy(false); setClearingAll(false); setBatchError('')
      setTargets([]); setMode('loading'); setProductAuthState('unknown')
      setMessage('전체 해제가 중단되었어요. 남은 알림 설정을 확인해 주세요.')
    }
    const leave = () => {
      if (statusRequest.current?.version === version.current) version.current++
      interruptBatch()
    }
    const refreshVisibleStatus = () => {
      if (!document.hidden && navigator.onLine !== false) refreshStatus()
    }
    const visibilityChanged = () => {
      if (document.hidden) leave()
      else refreshVisibleStatus()
    }
    resetSession()
    window.addEventListener('focus', refreshVisibleStatus)
    window.addEventListener('online', refreshVisibleStatus)
    window.addEventListener('offline', leave)
    window.addEventListener('blur', leave)
    document.addEventListener('visibilitychange', visibilityChanged)
    return () => {
      version.current++
      batchController.current?.abort()
      window.removeEventListener('focus', refreshVisibleStatus)
      window.removeEventListener('online', refreshVisibleStatus)
      window.removeEventListener('offline', leave)
      window.removeEventListener('blur', leave)
      document.removeEventListener('visibilitychange', visibilityChanged)
    }
  }, [refreshStatus, resetSession])

  useEffect(() => {
    if (!dialog && !busy && !failed && restoreFocus.current) {
      restoreFocus.current = false
      trigger.current?.focus({ preventScroll: true })
    }
  }, [busy, failed, dialog])

  useEffect(() => {
    if (!message) return
    const timer = window.setTimeout(() => setMessage(''), 5000)
    return () => window.clearTimeout(timer)
  }, [message])

  const eventFor = useCallback((selection: Selection, eventType: NotificationEventType): NotificationInterestEvent => ({
    eventId: crypto.randomUUID(), eventType, source: selection.source,
    ...(eventType === 'CONFIRMED' || eventType === 'CANCELLED'
      ? { expectedUserId: memberId.current, expectedSettingsRevision: revision.current, ...(eventType === 'CONFIRMED' ? { noticeVersion } : {}) }
      : { sessionId: session.current ?? undefined }),
    targetType: selection.target.type, targetId: selection.target.id,
    ...(eventType === 'CONFIRMED' && selection.target.eligibleOnly !== undefined ? { eligibleOnly: selection.target.eligibleOnly } : {}),
  }), [noticeVersion])

  const send = useCallback(async (action: Action) => {
    if (inFlight.current) return
    const version = ++requestVersion.current
    const privacyGeneration = consentStore.generation()
    inFlight.current = true
    const previousTargets = targets
    setTargets(current => {
      const remaining = current.filter(target => requestedKey(target) !== requestedKey(action.target))
      return action.event.eventType === 'CANCELLED' ? remaining : withTarget(current, action.target)
    })
    setDialog(null)
    setRescoping(rescopes(action))
    setBusy(true); setFailed(null); setMessage(''); setBatchError('')
    let refreshAfterResponse = false
    try {
      const result = await repository.record(action.event)
      if (version !== requestVersion.current) return
      if (privacyGeneration !== consentStore.generation() || action.event.expectedUserId !== memberId.current) { refreshAfterResponse = true; return }
      captureCompletion(action, result)
      if (result?.settingsRevision !== undefined) revision.current = result.settingsRevision
      if (!isApplied(action, result)) {
        refreshAfterResponse = true
        restoreFocus.current = true
        setDialog(null)
        setMessage('처리 결과를 확인하지 못했어요. 현재 알림 설정을 다시 확인해 주세요.')
        return
      }
      batchRetries.current.delete(requestedKey(action.target))
      const cancelled = result?.currentTarget ? !result.currentTarget.active : action.event.eventType === 'CANCELLED'
      if (cancelled) waitingScopes.current.delete(requestedKey(action.target))
      const saved = { ...action.target, eligibleOnly: result?.currentTarget?.eligibleOnly }
      // 저장하는 동안 같은 지역을 다시 바꿨으면 그 값을 화면에 남기고 이어서 저장한다.
      const shown = waitingScopes.current.get(requestedKey(saved))?.target ?? saved
      setTargets((current) => {
        const remaining = current.filter((target) => requestedKey(target) !== requestedKey(action.target))
        return cancelled ? remaining : withTarget(current, shown)
      })
      if (cancelled !== (action.event.eventType === 'CANCELLED')) {
        setDialog(null)
        restoreFocus.current = true
        setMessage('현재 서버의 알림 설정을 반영했어요.')
      } else if (cancelled) {
        setDialog(null)
        restoreFocus.current = true
        setMessage(`${action.target.name} 알림 설정을 해제했어요.`)
      } else if (rescopes(action)) {
        setMessage(`${shortRegionName(saved.name)} · ${saved.eligibleOnly ? '내 조건에 맞는 새 공고만' : '모든 새 공고'}`)
      } else {
        setDialog('completed')
      }
    } catch (error) {
      if (version !== requestVersion.current) return
      if (privacyGeneration !== consentStore.generation() || action.event.expectedUserId !== memberId.current) { refreshAfterResponse = true; return }
      if (rescopes(action)) {
        // 답을 받지 못한 저장 뒤로는 이어서 보내지 않으므로 기다리던 지역도 함께 되돌린다.
        const undone = [...waitingScopes.current.values(), action]
        waitingScopes.current.clear()
        setTargets((current) => undone.reduce((next, { target, previousScope }) => withTarget(next, { ...target, eligibleOnly: previousScope }), current))
      } else {
        setTargets(previousTargets)
      }
      captureFailure(action)
      if (error instanceof NotificationRequestError && [401, 409].includes(error.status)) {
        refreshAfterResponse = true
        setDialog(null)
        setMessage('설정이 변경됐어요. 현재 상태를 확인하고 다시 선택해 주세요.')
      } else { setDialog(null); setFailed({ ...action, reloadRequired: error instanceof NotificationRequestError && error.status === 400 }) }
    } finally {
      if (version === requestVersion.current) {
        inFlight.current = false; setBusy(false); setRescoping(false)
        if (refreshAfterResponse) { waitingScopes.current.clear(); refreshStatus() }
      }
    }
  }, [refreshStatus, repository, targets])

  const request = useCallback((selection: Selection, button: HTMLButtonElement) => {
    if (mode === 'error') {
      if (retrying) return
      setRetrying(true)
      void reconcileStatus().then((loaded) => {
        setRetrying(false)
        if (loaded) pendingRequest.current = { selection, button }
        else setMessage('알림 상태를 불러오지 못했어요. 잠시 후 다시 눌러 주세요.')
      })
      return
    }
    if (inFlight.current || dialog || failed || mode === 'loading') return
    const key = requestedKey(selection.target)
    const isRequested = requested.has(key)
    const { key: cancelledKey, at } = lastCancel.current
    if (isRequested && cancelledKey && cancelledKey !== key && performance.now() - at < REPEATED_CANCEL_MS) return
    trigger.current = button
    captureProductEvent('notification_cta_clicked', { target_type: selection.target.type, target_id: selection.target.id,
      source: selection.source, action: isRequested ? 'cancel' : 'subscribe' })
    if (mode === 'guest') { setDialog('login'); return }
    if (!isRequested) { setSelection(selection); setDialog('confirm'); return }
    lastCancel.current = { key, at: performance.now() }
    captureProductEvent('notification_cancel_requested', {
      target_type: selection.target.type, target_id: selection.target.id, source: selection.source,
    })
    void send({ ...selection, event: eventFor(selection, 'CANCELLED'), authState: mode,
      pageName: window.location.pathname === '/mypage/notifications' ? 'notification_settings' : 'explorer' })
  }, [dialog, eventFor, failed, mode, reconcileStatus, requested, retrying, send])

  const scopeBlocked = mode !== 'member' || dialog !== null || failed !== null || busy && !rescoping
  const sendScope = useCallback(({ target, previousScope }: WaitingScope) => {
    const selection: Selection = { target, source: 'SETTING' }
    void send({ ...selection, event: eventFor(selection, 'CONFIRMED'), authState: 'member', pageName: 'notification_settings', previousScope })
  }, [eventFor, send])

  const changeEligibleOnly = useCallback((target: NotificationTarget, eligibleOnly: boolean, button: HTMLButtonElement) => {
    if (scopeBlocked) return
    if (!noticeVersion) { setMessage('알림 안내를 불러오고 있어요. 잠시 후 다시 눌러 주세요.'); return }
    trigger.current = button
    const rescoped = { ...target, eligibleOnly }
    const previousScope = waitingScopes.current.get(requestedKey(target))?.previousScope ?? target.eligibleOnly === true
    if (!inFlight.current) { sendScope({ target: rescoped, previousScope }); return }
    if (eligibleOnly === previousScope) waitingScopes.current.delete(requestedKey(target))
    else waitingScopes.current.set(requestedKey(target), { target: rescoped, previousScope })
    setTargets((current) => withTarget(current, rescoped))
  }, [noticeVersion, scopeBlocked, sendScope])

  useEffect(() => {
    if (scopeBlocked || inFlight.current) return
    const [next] = waitingScopes.current
    if (!next) return
    waitingScopes.current.delete(next[0])
    sendScope(next[1])
  }, [busy, scopeBlocked, sendScope])

  useEffect(() => {
    const pending = pendingRequest.current
    if (!pending || mode === 'loading' || mode === 'error') return
    pendingRequest.current = null
    // 조회 실패 중 누른 '알림 받기'를 복구된 구독의 취소로 바꾸지 않는다.
    if (requested.has(requestedKey(pending.selection.target))) {
      setMessage('이미 알림을 받고 있어요.')
      return
    }
    request(pending.selection, pending.button)
  }, [mode, request, requested])

  const clearAll = useCallback(async (button: HTMLButtonElement, selection?: readonly NotificationTarget[]) => {
    if (mode !== 'member' || inFlight.current || dialog || failed || targets.length === 0) return
    const selectedKeys = selection && new Set(selection.map(requestedKey))
    const batch = selectedKeys ? targets.filter(target => selectedKeys.has(requestedKey(target))) : targets
    if (batch.length === 0) return
    const batchKeys = new Set(batch.map(requestedKey))
    const version = ++requestVersion.current
    const privacyGeneration = consentStore.generation()
    trigger.current = button
    inFlight.current = true
    batchInFlight.current = true
    const controller = new AbortController()
    batchController.current = controller
    setBusy(true); setClearingAll(true); setBatchError(''); setMessage('')
    const remainingKeys = new Set(batchKeys)
    setTargets(targets.filter(target => !batchKeys.has(requestedKey(target))))
    const pageName = window.location.pathname === '/mypage/notifications' ? 'notification_settings' : 'explorer'
    let failures = 0
    let refreshAfterResponse = false
    for (const target of batch) {
      if (version !== requestVersion.current) return
      const key = requestedKey(target)
      const event = batchRetries.current.get(key) ?? eventFor({ target, source: 'SETTING' }, 'CANCELLED')
      batchRetries.current.set(key, event)
      const action: Action = { target, source: 'SETTING', event, authState: mode, pageName }
      captureProductEvent('notification_cancel_requested', { target_type: target.type, target_id: target.id, source: 'SETTING' })
      try {
        const result = await repository.record(event, controller.signal)
        if (version !== requestVersion.current) return
        if (privacyGeneration !== consentStore.generation() || action.event.expectedUserId !== memberId.current) { refreshAfterResponse = true; break }
        captureCompletion(action, result)
        if (result?.settingsRevision !== undefined) revision.current = result.settingsRevision
        if (!isApplied(action, result)) {
          batchRetries.current.delete(key)
          refreshAfterResponse = true
          continue
        }
        batchRetries.current.delete(key)
        if (result?.currentTarget?.active) { refreshAfterResponse = true; continue }
        remainingKeys.delete(key)
      } catch (error) {
        if (version !== requestVersion.current) return
        if (privacyGeneration !== consentStore.generation() || action.event.expectedUserId !== memberId.current) { refreshAfterResponse = true; break }
        captureFailure(action)
        failures++
        if (error instanceof NotificationRequestError && [401, 409].includes(error.status)) { batchRetries.current.delete(key); refreshAfterResponse = true; break }
        // An unknown write may have advanced the revision. Stop until its identical retry resolves.
        break
      }
    }
    setTargets(targets.filter(target => !batchKeys.has(requestedKey(target)) || remainingKeys.has(requestedKey(target))))
    inFlight.current = false
    batchInFlight.current = false
    batchController.current = null
    setBusy(false); setClearingAll(false)
    if (refreshAfterResponse) {
      setMode('loading')
      setMessage('처리 결과를 확인하지 못했어요. 현재 알림 설정을 다시 확인해 주세요.')
      reconcileStatus(true)
    } else if (failures > 0) {
      setBatchError(`${selection ? remainingKeys.size : failures}개 설정을 해제하지 못했어요. 남은 항목을 다시 해제해 주세요.`)
    } else {
      setMessage(selection ? '선택한 알림을 해제했어요.' : '알림 설정을 모두 해제했어요.')
    }
  }, [dialog, eventFor, failed, mode, reconcileStatus, repository, targets])

  const expose = useCallback((selection: Selection) => {
    if (!analyticsCollectionAllowed()) return
    session.current ??= crypto.randomUUID()
    const key = `toadzip.notification-interest.exposed:${selection.source}:${selection.target.type}:${selection.target.id}`
    if (exposed.current.has(key) || readStorage('sessionStorage', key) === '1') return
    const privacyGeneration = consentStore.generation()
    exposed.current.add(key)
    captureProductEvent('notification_cta_viewed', { target_type: selection.target.type, target_id: selection.target.id, source: selection.source },
      { dedupeKey: `${session.current}:${key}` })
    void repository.record(eventFor(selection, 'EXPOSED')).then((result) => {
      if (!result || privacyGeneration !== consentStore.generation() || !analyticsCollectionAllowed()) return
      writeStorage('sessionStorage', key, '1')
    }).catch(() => { exposed.current.delete(key) })
  }, [eventFor, repository])

  const context = useMemo(() => ({ userId, updating: busy, blocked: mode === 'loading' || mode === 'error' || busy || dialog !== null || failed !== null, scopeBlocked,
    setFeedbackContainer, mode, retrying, requested, targets, request, changeEligibleOnly, expose, resetSession, refreshStatus, clearAll, clearingAll, batchError }), [userId, clearAll, clearingAll, batchError, busy, changeEligibleOnly, dialog, expose, failed, mode, request, requested, retrying, scopeBlocked, targets, resetSession, refreshStatus])
  function dismiss() { if (busy) return; restoreFocus.current = true; setDialog(null); setFailed(null); setSelection(null) }

  return <InterestContext.Provider value={context}>
    {children}
    {dialog === 'login' && <LoginModal loginFailed={false} sessionError={false} onClose={dismiss} returnFocusRef={trigger} />}
    {dialog === 'confirm' && selection && <SubscribeDialog target={selection.target} disabled={busy || !noticeVersion} onDismiss={dismiss}
      onConfirm={(target) => {
        const confirmed: Selection = { ...selection, target }
        setSelection(confirmed)
        void send({ ...confirmed, event: eventFor(confirmed, 'CONFIRMED'), authState: 'member',
          pageName: window.location.pathname === '/mypage/notifications' ? 'notification_settings' : 'explorer',
          completeAnalytics: prepareNotificationCompletion() })
      }}>
      {!noticeVersion && <p className={styles.hint} role="status">신청 안내를 확인하고 있어요.</p>}
    </SubscribeDialog>}
    {dialog === 'completed' && selection && <InterestDialog onDismiss={dismiss}>
      <h2 id="notification-interest-title">알림을 설정했어요</h2>
      <p className={styles.description} role="status">{selection.target.name}{selection.target.type === 'ANNOUNCEMENT' ? '의 주요 일정을' : selection.target.eligibleOnly ? '에서 내 조건에 맞는 공고를' : '의 새 공고를'} 알림 보관함으로 알려 드려요.</p>
      <div className={styles.actions}><Button onClick={dismiss}>확인</Button></div>
    </InterestDialog>}
    {failed && <InterestDialog label="알림 요청 오류" onDismiss={dismiss}>
      <div className={styles.error} role="alert"><p>{failed.reloadRequired ? '알림 대상이나 안내가 변경됐어요. 새로고침한 뒤 다시 신청해 주세요.' : failed.event.eventType === 'CANCELLED'
        ? '알림 해제를 완료하지 못했어요. 다시 시도해 주세요.' : '알림 설정을 저장하지 못했어요. 다시 시도해 주세요.'}</p></div>
      <div className={styles.actions}>
        <Button onClick={() => { if (failed.reloadRequired) window.location.reload(); else void send(failed) }}>{failed.reloadRequired ? '새로고침' : '다시 시도'}</Button>
        <Button variant="secondary" onClick={dismiss}>닫기</Button>
      </div>
    </InterestDialog>}
    {!dialog && !failed && message && (feedbackContainer
      ? createPortal(<p className={styles.inlineFeedback} role="status">{message}</p>, feedbackContainer)
      : <div className={styles.feedback}><p role="status">{message}</p></div>)}
  </InterestContext.Provider>
}

function SubscribeDialog({ target, disabled, onDismiss, onConfirm, children }: {
  readonly target: NotificationTarget
  readonly disabled: boolean
  readonly onDismiss: () => void
  readonly onConfirm: (target: NotificationTarget) => void
  readonly children?: ReactNode
}) {
  const conditions = useConditions()
  const [chosen, setChosen] = useState(false)
  const eligibleOnly = chosen && conditions.hasProfile
  const title = `${{ REGION: '지역', ANNOUNCEMENT: '공고', COMPLEX: '단지' }[target.type]} 알림을 신청할까요?`
  return <InterestDialog onDismiss={onDismiss} label={title}>
    <h2>{title}</h2>
    <div className={styles.target}>{target.name}</div>
    <p className={styles.description}>{target.type === 'ANNOUNCEMENT' ? '접수·서류 제출·당첨 발표·계약 일정을 전날 오전 9시에 알림 보관함으로 알려 드려요.'
      : `${eligibleOnly ? '내 조건에 맞는' : '새'} 공고가 올라오면 알림 보관함에 알려 드려요.`}</p>
    {target.type === 'REGION' && conditions.mode === 'member' && <div className={styles.scope}>
      <label className={styles.choice}>
        <input type="checkbox" checked={eligibleOnly} disabled={!conditions.hasProfile} onChange={(event) => setChosen(event.target.checked)} />
        내 조건에 맞는 공고만 받기
      </label>
      {eligibleOnly && <UndecidedExcluded chosen />}
      {!conditions.hasProfile && <Button variant="secondary" size="md" onClick={() => {
        // 이 범위로 받으려고 조건을 넣으러 가므로, 저장하고 돌아오면 고른 채로 보인다.
        setChosen(true)
        conditions.openInput({ mode: 'full', step: 1, origin: 'mypage' }, { resume: true })
      }}>내 조건 입력</Button>}
    </div>}
    <div className={styles.actions}>
      <Button variant="secondary" onClick={onDismiss}>취소</Button>
      <Button disabled={disabled} onClick={() => onConfirm(eligibleOnly ? { ...target, eligibleOnly } : target)}>신청하기</Button>
    </div>
    {children}
  </InterestDialog>
}

function InterestDialog({ children, onDismiss, label }: { readonly children: ReactNode; readonly onDismiss: () => void; readonly label?: string }) {
  const panel = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const element = panel.current
    setReplaySensitive('notification_form', true)
    showDialog(element)
    element?.querySelector<HTMLElement>('input:not(:disabled), button:not(:disabled)')?.focus()
    return () => { closeDialog(element); setReplaySensitive('notification_form', false) }
  }, [])

  function keyDown(event: KeyboardEvent<HTMLDialogElement>) {
    if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); onDismiss() }
    if (event.key !== 'Tab') return
    const controls = Array.from(panel.current?.querySelectorAll<HTMLElement>('input:not(:disabled), button:not(:disabled), a[href]') ?? [])
    const first = controls[0]
    const last = controls.at(-1)
    if (!first || !last) { event.preventDefault(); return }
    if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus() }
    if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus() }
  }

  // body 바로 아래에 띄워야 다른 창과 같은 움직임으로 나타난다.
  return createPortal(
      <dialog ref={panel} className={`${styles.dialog} ph-no-capture`} aria-modal="true" aria-label={label} aria-labelledby={label ? undefined : 'notification-interest-title'} onKeyDown={keyDown}
        onCancel={(event) => { event.preventDefault(); event.stopPropagation(); onDismiss() }}>
        {children}
      </dialog>,
    document.body,
  )
}

export function NotificationInterestButton({ target, source, iconOnly = false, appearance, label = '알림 받기' }: {
  /** 무엇의 알림인지 버튼에서 밝혀야 할 때 */
  readonly label?: string
  readonly target: NotificationTarget
  readonly source: NotificationEventSource
  readonly iconOnly?: boolean
  /** 상세 아래 행동 줄에서 공용 버튼 모양으로 보일 때. 알림을 받고 있으면 늘 secondary다. */
  readonly appearance?: 'primary' | 'secondary'
}) {
  const context = useContext(InterestContext)
  const button = useRef<HTMLButtonElement>(null)
  const expose = context?.expose
  const { type, id, name } = target
  const key = requestedKey(target)
  const isRequested = context?.requested.get(key) ?? false
  useEffect(() => {
    const element = button.current
    if (!element || !expose || typeof IntersectionObserver === 'undefined') return
    let intersecting = false
    let done = false
    const check = () => {
      if (done || !intersecting || document.visibilityState !== 'visible' || element.closest('[inert], [hidden]')) return
      const modals = Array.from(document.querySelectorAll<HTMLDialogElement>('dialog[open]'))
      if (modals.some((modal) => !modal.contains(element))) return
      done = true
      expose({ target: { type, id, name }, source })
    }
    const observer = new IntersectionObserver((entries) => {
      intersecting = entries.some((entry) => entry.isIntersecting)
      check()
    })
    const mutations = new MutationObserver(check)
    mutations.observe(document.body, { subtree: true, attributes: true, attributeFilter: ['open', 'hidden', 'inert'], childList: true })
    document.addEventListener('visibilitychange', check)
    observer.observe(element)
    return () => { observer.disconnect(); mutations.disconnect(); document.removeEventListener('visibilitychange', check) }
  }, [expose, id, name, source, type])

  if (!context) return null
  return (
    <button ref={button} type="button" className={iconOnly ? styles.bell : appearance ? buttonClassName({ size: 'lg', variant: isRequested ? 'secondary' : appearance }) : styles.button}
      aria-label={`${name} 알림 ${isRequested ? '취소' : '받기'}`} title={iconOnly ? (isRequested ? '알림 취소' : '알림 받기') : undefined}
      aria-pressed={isRequested} data-requested={isRequested}
      disabled={context.mode === 'error' ? context.retrying : context.blocked} aria-busy={context.retrying || context.updating || undefined}
      onClick={(event) => context.request({ target, source }, event.currentTarget)}>
      {!appearance && <Icon name="bell" filled={isRequested} data-state={isRequested ? 'requested' : 'idle'} />}
      {!iconOnly && (isRequested ? '알림 취소' : label)}
    </button>
  )
}
