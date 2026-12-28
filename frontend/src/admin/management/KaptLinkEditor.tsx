import { useEffect, useState } from 'react'
import { decideKaptLink, followKaptRule, loadKaptLink, type KaptLink } from './kaptLinkApi'
import styles from './KaptLinkEditor.module.css'

/** 관리비를 가져올 K-apt 단지를 주소와 세대수로 견주어 고른다. 누를 때마다 저장한다. */
export function KaptLinkEditor({ complexId, readOnly, onSaved, onBusyChange }: {
  readonly complexId: string
  readonly readOnly: boolean
  readonly onSaved: () => void
  readonly onBusyChange: (busy: boolean) => void
}) {
  const [link, setLink] = useState<KaptLink | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    setError('')
    loadKaptLink(complexId, controller.signal).then(next => { if (!controller.signal.aborted) setLink(next) })
      .catch(cause => { if (!controller.signal.aborted) setError(messageOf(cause)) })
    return () => controller.abort()
  }, [complexId, attempt])

  async function save(request: () => Promise<KaptLink>) {
    setBusy(true); onBusyChange(true); setError('')
    try { setLink(await request()); onSaved() }
    catch (cause) { setError(messageOf(cause)) }
    finally { setBusy(false); onBusyChange(false) }
  }

  const alert = error ? <div className="admin-alert" role="alert"><p>{error}</p>
    <button type="button" disabled={busy} onClick={() => setAttempt(value => value + 1)}>다시 조회</button></div> : null
  if (!link) return alert ?? <p role="status">관리비 연결을 불러오는 중…</p>

  return <>
    {alert}
    <div className={styles.editor} aria-busy={busy}>
      <dl className={styles.summary}>
        <div><dt>이 단지</dt><dd>{placeOf(link.roadAddress, link.householdCount)}</dd></div>
        <div><dt>연결</dt><dd>{statusOf(link)}</dd></div>
        <div><dt>공용관리비</dt><dd>{link.fee ? `${link.fee.month.replace('-', '.')} · 1㎡당 ${link.fee.commonFeePerArea.toLocaleString()}원` : '없음'}</dd></div>
      </dl>
      {readOnly ? null : <div className={styles.actions}>
        {link.decidedByAdmin
          ? <button type="button" disabled={busy} onClick={() => void save(() => followKaptRule(complexId, link.version))}>자동 연결로 되돌리기</button> : null}
        {link.linkedKaptCode || !link.decidedByAdmin
          ? <button type="button" disabled={busy} onClick={() => void save(() => decideKaptLink(complexId, link.version, null))}>맞는 단지 없음</button> : null}
      </div>}
      {link.candidates.length ? <ul className={styles.candidates} aria-label="K-apt 단지">{link.candidates.map(candidate => {
        const linked = candidate.kaptCode === link.linkedKaptCode
        return <li key={candidate.kaptCode}>
          <button type="button" aria-pressed={linked} disabled={busy || readOnly}
            onClick={() => { if (!linked || !link.decidedByAdmin) void save(() => decideKaptLink(complexId, link.version, candidate.kaptCode)) }}>
            <strong>{candidate.name}</strong>{linked ? <span className="admin-status">연결됨</span> : null}
            <small>{placeOf(candidate.roadAddress, candidate.householdCount)}</small>
          </button></li>
      })}</ul> : <p>같은 동에서 받은 K-apt 단지가 없습니다.</p>}
    </div>
  </>
}

function placeOf(address: string, households: number | null) {
  return households === null ? address : `${address} · ${households.toLocaleString()}세대`
}

function statusOf({ decidedByAdmin, linkedKaptCode }: KaptLink) {
  if (linkedKaptCode === null) return decidedByAdmin ? '맞는 단지 없음' : '미연결'
  return decidedByAdmin ? '직접 연결' : '자동 연결'
}

function messageOf(cause: unknown) {
  return cause instanceof Error ? cause.message : '관리비 연결을 처리하지 못했습니다.'
}
