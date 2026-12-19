import { useState } from 'react'
import { Switch } from '../../design-system/components/Switch'
import { useConfirm } from '../shared/ConfirmDialog'
import { changeAutoRun, loadAutoRun, type AutoRun } from './api'
import { OperationsStatus } from './OperationsStatus'
import { operationTime } from './presentation'
import { useOperationsQuery } from './useOperationsQuery'
import styles from './OperationsHome.module.css'

const publicationModes: Record<AutoRun['publicationMode'], string> = {
  OFF: '관리자 검토 뒤 반영', SHADOW: '판정만 기록', APPLY: '검증 통과 시 자동 공개',
}

/** 서버를 다시 띄우지 않고 공고 자동 수집과 공고문 PDF 자동 추출을 함께 켜고 끈다. 켜면 마감 전 추출 전 공고가 유료로 추출되므로 그 수를 보이고(받을 수 없는 첨부는 건너뛰어 최대치다) 켤 때만 확인을 받는다. */
export function AutoRunCard({ compact = false }: { compact?: boolean }) {
  const query = useOperationsQuery(loadAutoRun, 0)
  const [changed, setChanged] = useState<AutoRun | null>(null)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const [confirm, confirmDialog] = useConfirm()
  const current = changed ?? query.data
  async function toggle(setting: AutoRun) {
    const enable = !setting.enabled
    // 끄기는 유료 추출을 멈추는 쪽이고 언제든 다시 켤 수 있어 묻지 않는다.
    if (enable && !(await confirm({ title: '자동 수집·추출을 켤까요?', body: `LH·SH·GH 공고를 서버가 스스로 수집하고, 마감 전 추출 전 공고 최대 ${setting.notExtracted.toLocaleString('ko-KR')}건이 차례로 유료 추출됩니다(동시 ${setting.maxInFlight}건).`, confirmLabel: '켜기' }))) return
    setSaving(true)
    setError('')
    try {
      setChanged(await changeAutoRun(enable))
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : '자동 수집·추출 설정을 바꾸지 못했습니다.')
    } finally {
      setSaving(false)
    }
  }
  const control = current && <Switch label="자동 수집·추출" checked={current.enabled} disabled={saving} onChange={() => void toggle(current)} />
  const status = <>
    {!changed && <OperationsStatus query={query} showPending />}
    {error && <p className={styles.error} role="alert">변경 실패: {error}</p>}
    {confirmDialog}
  </>
  if (compact) return <div className={styles.autoRunToggle}>
    <span>자동 수집·추출</span>{control}{status}
  </div>
  return <section className={`${styles.panel} ${styles.autoRun}`} aria-label="자동 수집·추출">
    <div className={styles.autoRunTop}>
      <h2>자동 수집·추출</h2>
      {current && <span data-enabled={current.enabled}>{current.enabled ? '켜짐' : '꺼짐'}</span>}
      {control}
    </div>
    {current && <>
      <dl>
        <div><dt>공개 방식</dt><dd>{publicationModes[current.publicationMode]}</dd></div>
        <div><dt>추출 전 공고</dt><dd>최대 {current.notExtracted.toLocaleString('ko-KR')}건</dd></div>
        <div><dt>진행 중</dt><dd>{current.inFlight} / 동시 {current.maxInFlight}건</dd></div>
      </dl>
      {current.updatedBy && <p className={styles.message}>마지막 변경 {current.updatedBy} · <time dateTime={current.updatedAt ?? undefined}>{operationTime(current.updatedAt)}</time></p>}
    </>}
    {status}
  </section>
}
