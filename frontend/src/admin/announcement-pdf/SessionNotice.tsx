import { useEffect, useState } from 'react'
import { getCurrentAdmin } from '../auth/api'
import type { DraftStatus } from './useCorrectionDraft'
import styles from './PdfCorrection.module.css'

/** 서버 만료 시각은 응답에 없다. 마지막 임시저장 이후 장시간 머물면 확인을 제안하고 자동 연장은 하지 않는다. */
export function SessionNotice({ status, save }: { status: DraftStatus; save: () => Promise<void> }) {
  const [idle, setIdle] = useState(false)
  const [failed, setFailed] = useState(false)
  const saved = status.state === 'saved' ? status.at : null
  useEffect(() => {
    if (idle) return
    const timer = window.setTimeout(() => setIdle(true), 20 * 60_000)
    return () => window.clearTimeout(timer)
  }, [idle, saved])
  useEffect(() => {
    if (status.state !== 'pending') return
    const flush = () => { if (document.hidden) void save() }
    document.addEventListener('visibilitychange', flush)
    return () => document.removeEventListener('visibilitychange', flush)
  }, [save, status.state])
  async function check() {
    try {
      await getCurrentAdmin()
      setFailed(false); setIdle(false)
      if (status.state === 'pending' || status.state === 'failed') await save()
    } catch { setFailed(true) }
  }
  if (!idle && status.state !== 'failed' && !failed) return null
  return <div role="alert" className={styles.warningNote}>
    {failed || status.state === 'failed' ? <>입력을 유지하려면 이 창을 열어 두세요. <a href="/admin/login" target="_blank" rel="noreferrer">새 창에서 다시 로그인</a> 후 </> : '장시간 저장하지 않아 로그인이 만료될 수 있습니다. '}
    <button type="button" className={styles.stTextButton} onClick={() => void check()}>로그인 상태 확인</button>
  </div>
}
