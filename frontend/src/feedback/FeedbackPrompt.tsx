import { useEffect, useState } from 'react'
import { useLocation } from 'react-router'
import { Icon } from '../design-system/components/Icon'
import { parseDetailPath } from '../explorer-location/detailLocation'
import { FeedbackLink } from './FeedbackLink'
import styles from './FeedbackPrompt.module.css'

import { DISMISSED, STARTED, DISMISS_EVENT, dismissFeedbackPrompt } from './feedbackPromptSession'

/** 집이나 공고를 하나라도 열어 본 뒤에야 써 본 소감을 묻는다. 보고 있는 상세는 가리지 않는다. */
export function FeedbackPrompt() {
  const { kind } = parseDetailPath(useLocation().pathname)
  const reading = kind === 'complex' || kind === 'announcement'
  const [visible, setVisible] = useState(false)
  const [used, setUsed] = useState(() => {
    try { return sessionStorage.getItem(STARTED) !== null } catch { return false }
  })
  if (reading && !used) setUsed(true)
  useEffect(() => {
    if (!used) return
    let dismissed = false
    let start = Date.now()
    if (!Number.isFinite(start)) return
    try {
      if (sessionStorage.getItem(DISMISSED)) return
      const saved = sessionStorage.getItem(STARTED)
      if (saved && Number.isFinite(Number(saved))) start = Number(saved)
      else sessionStorage.setItem(STARTED, String(start))
    } catch { /* Continue without persistent session state. */ }
    const show = () => {
      if (!dismissed && Date.now() - start >= 10_000 && document.visibilityState === 'visible') setVisible(true)
    }
    const dismiss = () => { dismissed = true; setVisible(false) }
    const timer = window.setTimeout(show, Math.max(0, 10_000 - (Date.now() - start)))
    document.addEventListener('visibilitychange', show)
    window.addEventListener(DISMISS_EVENT, dismiss)
    return () => {
      window.clearTimeout(timer)
      document.removeEventListener('visibilitychange', show)
      window.removeEventListener(DISMISS_EVENT, dismiss)
    }
  }, [used])
  return visible && !reading ? <aside className={styles.prompt} data-map-bottom-card aria-label="의견 요청">
    <button type="button" className={styles.close} aria-label="의견 요청 닫기" onClick={dismissFeedbackPrompt}><Icon name="close" size={20} /></button>
    <p>복덕방, 써 보니 어떠셨나요?</p>
    <FeedbackLink onClick={dismissFeedbackPrompt}>의견을 들려주세요 <Icon name="right" size={18} /></FeedbackLink>
  </aside> : null
}
