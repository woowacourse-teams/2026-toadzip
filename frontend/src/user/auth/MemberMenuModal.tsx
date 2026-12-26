import { setReplaySensitive } from '../../analytics/productAnalytics'
import { useLayoutEffect, useId, useRef, useState, type ReactNode, type RefObject } from 'react'
import { createPortal } from 'react-dom'
import { NotificationInbox, type InboxView } from '../../notifications/NotificationInbox'
import { useNotificationInterests } from '../../notifications/interest/NotificationInterestContext'
import { NotificationSettings } from '../../notifications/interest/NotificationSettings'
import { Icon } from '../../design-system/components/Icon'
import styles from './MemberMenuModal.module.css'
import { closeDialog, showDialog } from '../../design-system/exitMotion'

/** 알림에서 연 공고의 상세. 모바일에서는 보관함 위로 올라와 덮는다. */
const DETAIL_LAYER = '.housing-detail-layer'

export function MemberMenuModal({ view, onClose, onOpenAnnouncement, restoredInbox = null, returnFocusRef, children, inboxOnly = false }: {
  readonly inboxOnly?: boolean
  readonly view: 'inbox' | 'settings' | 'account'
  readonly onClose: () => void
  /** 정하지 않으면 바로 공고 주소로 간다. */
  readonly onOpenAnnouncement?: (announcementId: string, left: InboxView) => void
  /** 알림에서 연 공고를 닫고 돌아왔으면 떠나기 전 모습 */
  readonly restoredInbox?: InboxView | null
  readonly returnFocusRef: RefObject<HTMLElement | null>
  readonly children?: ReactNode
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const feedbackRef = useRef<HTMLDivElement>(null)
  const setFeedbackContainer = useNotificationInterests()?.setFeedbackContainer
  useLayoutEffect(() => {
    if (view === 'account') return
    setFeedbackContainer?.(feedbackRef.current)
    return () => setFeedbackContainer?.(null)
  }, [setFeedbackContainer, view])
  const closeRef = useRef<HTMLButtonElement>(null)
  const titleId = useId()
  const title = view === 'account' ? '마이페이지' : '알림 보관함'
  const [activeTab, setActiveTab] = useState<'received' | 'settings'>(view === 'settings' ? 'settings' : 'received')
  const receivedRef = useRef<HTMLButtonElement>(null)
  const settingsRef = useRef<HTMLButtonElement>(null)
  const tabId = useId()
  const opening = useRef(false)
  const returning = useRef(restoredInbox !== null)
  const openAnnouncement = onOpenAnnouncement && ((announcementId: string, left: InboxView) => {
    opening.current = true
    onOpenAnnouncement(announcementId, left)
  })
  useLayoutEffect(() => {
    const previous = returnFocusRef.current ?? document.activeElement
    const dialog = dialogRef.current
    setReplaySensitive('member_menu', true)
    showDialog(dialog, returning.current)
    closeRef.current?.focus({ preventScroll: true })
    return () => {
      closeDialog(dialog, opening.current ? DETAIL_LAYER : undefined)
      setReplaySensitive('member_menu', false)
      if (previous instanceof HTMLElement && previous.isConnected) previous.focus({ preventScroll: true })
    }
  }, [returnFocusRef])

  return createPortal(<dialog ref={dialogRef} className={`${styles.dialog} ph-no-capture`} aria-labelledby={titleId} aria-modal="true" data-panel={inboxOnly || undefined}
    onCancel={(event) => { event.preventDefault(); onClose() }}
    onKeyDown={(event) => event.stopPropagation()}
    onClick={(event) => {
      if (event.target !== event.currentTarget) return
      const rect = event.currentTarget.getBoundingClientRect()
      if (event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom) onClose()
    }}>
    <header className={styles.header}>
      <h2 id={titleId}>{title}</h2>
      <button ref={closeRef} className={styles.close} type="button" aria-label={`${title} 닫기`} onClick={onClose}>
        <Icon name="close" />
      </button>
    </header>
    {view !== 'account' ? <>
      {inboxOnly ? <div className={`${styles.panel} ${styles.inboxPanel}`}><NotificationInbox onOpen={openAnnouncement} restored={restoredInbox} /></div> : <>
      <div className={styles.tabs} role="tablist" aria-label="알림 구분"
        onKeyDown={(event) => {
          if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
          event.preventDefault()
          const next = event.key === 'Home' ? 'received' : event.key === 'End' ? 'settings' : activeTab === 'received' ? 'settings' : 'received'
          setActiveTab(next)
          ;(next === 'received' ? receivedRef : settingsRef).current?.focus()
        }}>
        <button ref={receivedRef} id={`${tabId}-received`} type="button" role="tab" aria-selected={activeTab === 'received'}
          aria-controls={`${tabId}-panel-received`} tabIndex={activeTab === 'received' ? 0 : -1} onClick={() => setActiveTab('received')}>받은 알림</button>
        <button ref={settingsRef} id={`${tabId}-settings`} type="button" role="tab" aria-selected={activeTab === 'settings'}
          aria-controls={`${tabId}-panel-settings`} tabIndex={activeTab === 'settings' ? 0 : -1} onClick={() => setActiveTab('settings')}>알림 설정</button>
      </div>
      <div className={styles.panel} id={`${tabId}-panel-received`} role="tabpanel" aria-labelledby={`${tabId}-received`} hidden={activeTab !== 'received'} tabIndex={0}>
        {activeTab === 'received' && <NotificationInbox onOpen={openAnnouncement} restored={restoredInbox} />}
      </div>
      <div className={styles.panel} id={`${tabId}-panel-settings`} role="tabpanel" aria-labelledby={`${tabId}-settings`} hidden={activeTab !== 'settings'} tabIndex={0}>
        {activeTab === 'settings' && <NotificationSettings />}
      </div>
      </>}
      <div className={styles.footer}>
        <div ref={feedbackRef} />
        {!inboxOnly && <button className={styles.confirm} type="button" onClick={onClose}>확인</button>}
      </div>
    </> : <div className={styles.account}>{children}</div>}
  </dialog>, document.body)
}
