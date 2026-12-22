import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { deliveryStates, listDeliveries } from '../notifications/deliveryApi'
import styles from './PdfCorrection.module.css'

/** 발송 API는 공고 단위다. 이번 보정으로 발송한 건이나 기기 수신 여부로 해석하지 않는다. */
export function DeliveryResult({ id }: { id: string }) {
  const [attempt, setAttempt] = useState(0)
  const [result, setResult] = useState('')
  useEffect(() => {
    const controller = new AbortController()
    const params = new URLSearchParams({ announcementId: id, page: '0', size: '20' })
    listDeliveries(params, controller.signal).then(({ items, totalElements }) => {
      if (controller.signal.aborted) return
      const counts = new Map<string, number>()
      for (const item of items) {
        const state = deliveryStates[item.deliveryStatus]
        counts.set(state, (counts.get(state) ?? 0) + 1)
      }
      const totals = [...counts].map(([state, count]) => `${state} ${count}건`).join(' · ')
      setResult(items.length ? (totalElements > items.length ? `전체 ${totalElements}건 중 최근 ${items.length}건 · ` : '') + totals : '아직 발송 기록 없음')
    }).catch(() => { if (!controller.signal.aborted) setResult('발송 기록 조회 실패') })
    return () => controller.abort()
  }, [id, attempt])
  return <p role="status">이 공고의 알림 · {result || '조회 중…'}{' '}
    <button className={styles.stTextButton} type="button" onClick={() => { setResult(''); setAttempt(attempt + 1) }}>다시 조회</button>{' '}
    <Link to={`/admin/notification-deliveries?announcementId=${id}`}>전체 발송 기록</Link>
  </p>
}
