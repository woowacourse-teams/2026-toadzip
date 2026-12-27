import { useEffect, useState, type ReactNode } from 'react'
import { Button } from '../../design-system/components/Button'
import type { AppliedEligibility } from '../announcement-json/api'
import type { Evidence } from './extraction'
import type { ExtractedEligibility } from './extractedEligibility'
import { EligibilityEditor } from './EligibilityEditor'
import { applyEligibility, checkNote, checkTarget, createEligibilityDraft, evidencePage, isNumberWarning, itemTarget, KIND_NAMES, loadEligibility, moveToDirectCheck, previewEligibilityDraft, requirementWarnings, ruleView, unjudgedReason, unmatchedWarnings, type Check, type Content, type NumberCheck, type RuleSet } from './eligibilityDraftApi'
import styles from './PdfCorrection.module.css'
import layout from './EligibilityDraftPanel.module.css'
import { useConfirm } from '../shared/ConfirmDialog'

const RECRUITMENT: Record<string, string> = { RECRUITING: '모집', UNKNOWN: '모집수 미확인', UPCOMING: '모집 예정', NOT_RECRUITING: '모집 안 함', CANCELLED: '취소' }

/**
 * PDF 보정의 신청자격 탭. 보정을 적용하면 서버가 같은 요청에서 최신 추출의 AI 신청자격과 적용한 공급행으로 신청자격을 만들어 곧바로 사용자에게
 * 반영하고(공고가 공개 전이면 저장만 한다), 잘못 읽힌 조건은 지우지 않고 '판정에서 빼기'로 공고문에서 확인할 자격으로 옮겨 곧바로 반영한다.
 * '직접 수정'을 누르면 탭 이름·조건 값·공고문에서 확인할 자격을 고쳐 곧바로 반영할 수 있다(EligibilityEditor).
 *
 * pdfActions가 false면(관리자 공고 상세의 신청자격 탭) PDF로 다시 반영하는 버튼과 PDF 안내를 두지 않는다.
 * direct면(매입임대 공고 상세) 보정을 거치지 않고 이 화면에서 추출만으로 바로 반영한다. 매입임대의 공급정보는 주택목록에서 오기 때문이다. 반영하기 전에는 다른
 * 화면과 같이 서버 변환 미리보기를 보인다. notice는 제목 아래에 그대로 둘 내용이다(읽은 공고문과 읽기 버튼).
 * onEvidence가 없으면(PDF 창이 없는 적용 결과 화면) 근거 버튼을 두지 않는다.
 * applied는 보정 적용 결과 화면이 넘기는, 서버가 보정과 함께 반영한 신청자격 결과다(그 결과를 알리고 지금 신청자격을 보인다). 서버가 신청자격을
 * 반영하지 않은 적용(신청자격 없이 공개)이면 null이고, 적용 결과 화면이 아니면 넘기지 않는다. 적용 결과 화면에서는 아직 신청자격이 없어도 반영 버튼을 둔다.
 * extracted는 보정 적용 전 탭이 넘기는, PDF에서 이미 뽑은 신청자격이다(없으면 null). 아직 신청자격이 없는 동안 서버 변환 미리보기를 보이고,
 * 미리보기를 받지 못하면 뽑은 내용을 그대로 보인다. 신청자격은 저장된 공급행에 경로를 이어 만들므로 적용 전에는 만들기 버튼을 두지 않는다.
 * extractedAt은 지금 열린 PDF를 마지막으로 추출한 시각이다. 저장된 신청자격이 그보다 먼저 저장된 것이면 보정을 적용할 때 새 추출로 바뀌므로,
 * 다른 탭처럼 바뀔 내용(서버 변환 미리보기)을 보이고 고치는 버튼은 두지 않는다. 미리보기를 받지 못하면 저장된 신청자격을 그대로 보이며 알린다.
 * 추출 뒤에 직접 고치거나 공개해 저장 시각이 새로워진 신청자격은 가려내지 못한다.
 * warnings는 워커가 신청자격을 읽으며 남긴 경고('숫자 확인 필요' 등)다. 이전 워커는 숫자가 원문과 맞지 않아도 판정에 썼으므로, 요건 문구가 같은 조건·목록 곁에
 * 어떻게 확인했는지와 함께 보이고, 어디에도 붙지 않은 경고만 위에 모은다. warnings가 없으면(적용 결과 화면) 숫자 대조 결과는 말하지 않는다.
 */
export function EligibilityDraftPanel({ comparison, announcementId, pdfSha256, onEvidence, applied, extracted, extractedAt, warnings, pdfActions = true, direct = false, notice }: { announcementId: string; pdfSha256: string | null; onEvidence?: (item: Evidence) => void; applied?: AppliedEligibility | null; extracted?: ExtractedEligibility | null; extractedAt?: string | null; warnings?: string[]; pdfActions?: boolean; direct?: boolean; notice?: ReactNode
  comparison?: { count: number; checked: boolean; onChange: (checked: boolean) => void } }) {
  const [current, setCurrent] = useState<RuleSet | null>(null)
  const [editing, setEditing] = useState(false)
  const [loaded, setLoaded] = useState(false)
  const [busy, setBusy] = useState(false)
  // scope가 있으면 그 묶음(신청 경로) 제목 아래에, 없으면 화면 위쪽에 보인다.
  const [message, setMessage] = useState<{ kind: 'error' | 'notice'; text: string; scope?: string } | null>(null)
  const [notices, setNotices] = useState<string[]>([])
  const [preview, setPreview] = useState<{ content: Content | null; error: string | null } | null>(null)
  const [confirm, confirmDialog] = useConfirm()
  // 이 화면에서 다시 반영한 추출. 추출 시각이 브라우저 시계에서 온 경우에도 다시 반영한 뒤에는 바뀔 내용으로 보지 않는다.
  const [reflectedAt, setReflectedAt] = useState<string | null>(null)
  const afterApply = applied !== undefined
  const inDetail = !pdfActions || direct
  const whenApplied = direct ? '반영하면' : '보정 내용을 적용하면'
  const newer = pdfActions && !afterApply && !!current?.updatedAt && !!extractedAt && extractedAt !== reflectedAt
    && Date.parse(current.updatedAt) < Date.parse(extractedAt)
  const previewing = loaded && (!current || newer) && !afterApply && !!extracted && !!pdfSha256

  useEffect(() => {
    if (!previewing) return
    const controller = new AbortController()
    previewEligibilityDraft(announcementId, pdfSha256!, controller.signal)
      .then(value => setPreview({ content: value, error: null }))
      .catch(error => { if (!controller.signal.aborted) setPreview({ content: null, error: errorText(error) }) })
    return () => controller.abort()
  }, [announcementId, pdfSha256, previewing])

  useEffect(() => {
    const controller = new AbortController()
    loadEligibility(announcementId, controller.signal)
      .then(value => { setCurrent(value); setLoaded(true) })
      .catch(error => { if (!controller.signal.aborted) { setMessage({ kind: 'error', text: errorText(error) }); setLoaded(true) } })
    return () => controller.abort()
  }, [announcementId])

  // 적용 결과는 화면을 연 동안 바뀌지 않는다. 처음 한 번만 알린다.
  useEffect(() => {
    if (!applied) return
    setNotices(applied.notices)
    setMessage(applied.error ? { kind: 'error', text: `보정은 적용했지만 신청자격을 반영하지 못했습니다. ${applied.error}` }
      : { kind: 'notice', text: applied.published ? '신청자격을 사용자 화면에 반영했습니다.' : '신청자격을 저장했습니다.' })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  async function run(action: () => Promise<string>, scope?: string) {
    setBusy(true); setMessage(null)
    try {
      setMessage({ kind: 'notice', text: await action(), scope })
    } catch (error) {
      setMessage({ kind: 'error', text: errorText(error), scope })
    } finally {
      setBusy(false)
    }
  }

  async function create() {
    if (!pdfSha256) return
    if (current && !(await confirm({ title: '최신 PDF 추출로 신청자격을 다시 만들까요?',
      body: '다시 만든 신청자격을 사용자 화면에 반영합니다. 직접 고친 내용과 판정에서 뺀 조건은 처음 상태로 돌아가며 되돌릴 수 없습니다.', confirmLabel: '다시 반영', tone: 'danger' }))) return
    make(pdfSha256, current)
  }

  function make(sha256: string, base: RuleSet | null) {
    setNotices([])
    void run(async () => {
      const created = await createEligibilityDraft(announcementId, sha256, base)
      setCurrent(created.ruleSet); setNotices(created.notices); setReflectedAt(extractedAt ?? null)
      return created.published ? '신청자격을 사용자 화면에 반영했습니다.' : '신청자격을 저장했습니다.'
    })
  }

  /** 사용자 화면의 판정이 곧바로 바뀌므로 먼저 확인받고, 결과는 누른 조건이 있던 묶음에 보인다. */
  async function exclude(content: Content, scopeId: string, check: Check) {
    if (!current) return
    if (!(await confirm({ title: '이 조건을 판정에서 뺄까요?',
      body: `"${check.label}" 조건을 공고문에서 확인할 자격으로 옮기고 ${current.status === 'PUBLISHED' ? '사용자 화면에 곧바로 반영합니다' : '저장한 뒤 사용자 화면 반영을 시도합니다'}. 이 조건이 걸린 신청 경로는 '지원 가능'으로 확정하지 않게 됩니다. 되돌리려면 ${direct ? '' : "'PDF로 보정'에서 "}신청자격을 다시 반영해야 합니다.`,
      confirmLabel: '판정에서 빼기' }))) return
    void run(async () => {
      const applied = await applyEligibility(announcementId, current, moveToDirectCheck(content, scopeId, check.id))
      setCurrent(applied.ruleSet)
      if (applied.published) return '판정에서 뺐습니다. 사용자 화면에 반영했습니다.'
      return applied.saved ? `판정에서 뺀 내용을 저장했지만 사용자 화면에는 아직 반영하지 못했습니다. ${applied.reason}`
        : `판정에서 빼지 못했습니다. ${applied.reason}`
    }, scopeId)
  }

  const upcoming = newer && previewing ? preview?.content ?? null : null
  const content = upcoming ? undefined : current?.content
  const shown = upcoming ?? content ?? preview?.content ?? null
  // 조건·목록 문구에 붙은 경고는 그 곁에 보인다. 신청자격·미리보기가 없으면 뽑은 요건 문구에 붙인다.
  const targets = shown ? [...shown.commonChecks, ...shown.paths.flatMap(item => item.checks)].map(checkTarget)
    .concat(shown.guidances.flatMap(item => item.items).map(itemTarget))
    : extracted?.groups.flatMap(group => group.requirements.map(item => ({ label: item.text, kind: KIND_NAMES[item.kind] }))) ?? []
  const loose = unmatchedWarnings(targets, warnings ?? [])
  const numbers: NumberCheck = warnings === undefined ? 'unknown' : loose.some(isNumberWarning) ? 'unmatched' : 'checked'
  const live = current?.status === 'PUBLISHED'
  // 결과 문구는 누른 조건이 있던 묶음에 보인다. 다른 곳에서 신청자격이 바뀌어 그 묶음이 없어졌으면 위쪽에 보인다.
  const scoped = !!message?.scope && (message.scope === 'common' || !!content?.paths.some(path => path.id === message.scope))
  if (current && editing) {
    return <section aria-labelledby="eligibility-draft-title">
      <h2 id="eligibility-draft-title">신청자격</h2>
      <EligibilityEditor announcementId={announcementId} ruleSet={current} onCancel={latest => { setCurrent(latest); setEditing(false) }} onSaved={applied => {
        setCurrent(applied.ruleSet); setEditing(false); setNotices([])
        setMessage(applied.published ? { kind: 'notice', text: '고친 신청자격을 사용자 화면에 반영했습니다.' }
          : { kind: 'error', text: `고친 내용을 저장했지만 사용자 화면에는 아직 반영하지 못했습니다. ${applied.reason}` })
      }} />
    </section>
  }
  const actions = <div className={styles.actions}>
    {current && !upcoming && <Button variant="secondary" onClick={() => { setMessage(null); setEditing(true) }} disabled={busy}>직접 수정</Button>}
    {pdfActions && (current || afterApply || (direct && pdfSha256)) && <Button onClick={() => void create()} disabled={busy || !loaded || !pdfSha256}>{current ? 'PDF 추출로 다시 반영' : '신청자격 반영하기'}</Button>}
  </div>
  const title = <h2 id="eligibility-draft-title">신청자격</h2>
  return <section className={inDetail ? layout.detail : undefined} aria-labelledby="eligibility-draft-title">
    {inDetail ? <header className={layout.header}>{title}{actions}</header> : title}
    {notice}
    {comparison && extracted && <section className={styles.eligibilitySource} aria-label="신청자격 원문 대조">
      <strong>PDF에서 읽은 신청자격 · {comparison.count}개</strong>
      <p>원문과 대조한 뒤 보정과 함께 반영합니다. 저장된 조건이 바뀔 수 있습니다.</p>
      {extracted.groups.map((group, index) => <details key={index}>
        <summary>{group.title} · {group.requirements.length + group.qualifications.length}개</summary>
        <ul>{group.requirements.map((item, at) => <li key={at}>{item.text}{' '}
          {item.evidence && onEvidence ? <button type="button" className={styles.stTextButton} onClick={() => onEvidence(item.evidence!)}>PDF {item.evidence.page}쪽</button>
            : <strong className={styles.removalNote}>근거 위치 미확인</strong>}
          <Reasons reasons={requirementWarnings({ label: item.text, kind: KIND_NAMES[item.kind] }, warnings ?? [])} />
        </li>)}
          {group.qualifications.map((label, at) => <li key={at}>{label}</li>)}</ul>
      </details>)}
      {extracted.exclusions.map((item, index) => <details key={index}><summary>신청 제한 · {item.title}</summary>{item.body}</details>)}
      <label><input type="checkbox" checked={comparison.checked} onChange={event => comparison.onChange(event.target.checked)} />신청자격을 PDF 원문과 대조했습니다</label>
    </section>}
    {upcoming && <p><strong>{whenApplied} 아래 조건으로 신청자격이 바뀝니다.</strong>{live ? ` ${direct ? '반영' : '적용'}하기 전까지 사용자 화면에는 이전 신청자격이 나갑니다.` : ''}</p>}
    {current && !upcoming && !live && <div className={`${styles.warningNote} ${layout.pending}`}>
      <p className={layout.pendingLine}><strong>아직 사용자 화면에 반영되지 않은 신청자격입니다.</strong> 사용자에게는 아래 내용이 나가지 않고, 이전에 반영한 신청자격이 있으면 그것이 나갑니다.</p>
      <p className={layout.pendingLine}>{!direct ? <>공고가 공개 전이면 공고를 공개한 뒤 보정을 다시 적용하면 반영됩니다. 공개된 공고라면 &lsquo;직접 수정&rsquo;으로 저장하거나 &lsquo;PDF로 보정&rsquo;을 다시 적용하면 반영을 다시 시도하고, 반영하지 못하면 이유를 알려 줍니다.</>
        : <>공고를 공개한 뒤 &lsquo;PDF 추출로 다시 반영&rsquo;을 누르거나 &lsquo;직접 수정&rsquo;으로 저장하면 반영됩니다.</>}</p>
    </div>}
    {pdfActions && current && !upcoming && live && <p>사용자 화면에 나가는 신청자격입니다. 잘못 읽힌 조건만 &lsquo;판정에서 빼기&rsquo;(공고문에서 확인할 자격으로 내려가고, 그 신청 경로는 &lsquo;지원 가능&rsquo;으로 확정하지 않습니다)나 &lsquo;직접 수정&rsquo;으로 고칩니다.</p>}
    {!inDetail && actions}
    {newer && !upcoming && preview?.error && <p role="alert" className={styles.warningNote}>{`${whenApplied} 신청자격이 새 PDF 추출로 바뀌는데, 바뀔 내용을 불러오지 못해 지금 저장된 신청자격을 보입니다. ${preview.error}`}</p>}
    {upcoming && <Converted content={upcoming} warnings={warnings} numbers={numbers} onEvidence={onEvidence} />}
    {!inDetail && !pdfSha256 && <p className={styles.hint}>PDF를 열면 신청자격을 반영할 수 있습니다.</p>}
    {message && !scoped && <Message message={message} />}
    {notices.length > 0 && <div className={styles.warningNote}><p><strong>확인할 점</strong></p><ul>{notices.map(item => <li key={item}>{item}</li>)}</ul></div>}
    {loose.length > 0 && <div className={styles.warningNote}><p><strong>PDF에서 읽으며 확인할 점</strong></p><ul>{loose.map(item => <li key={item}>{item}</li>)}</ul></div>}
    {loaded && !current && !afterApply && (extracted && preview?.content
      ? <>
        <p>{whenApplied} 아래 조건과 저장된 공급정보로 신청자격이 만들어져 사용자 화면에 곧바로 반영됩니다.</p>
        <Converted content={preview.content} warnings={warnings} numbers={numbers} onEvidence={onEvidence} />
      </>
      : comparison ? preview?.error && <p role="alert" className={styles.warningNote}>판정 조건 미리보기를 불러오지 못했습니다. {preview.error}</p>
      : extracted
      ? <>
        <p>{whenApplied} 아래 내용과 저장된 공급정보로 신청자격이 만들어져 사용자 화면에 곧바로 반영됩니다.</p>
        {preview?.error && <p role="alert" className={styles.warningNote}>{`판정 조건 미리보기를 불러오지 못해 뽑은 내용을 그대로 보입니다. ${preview.error}`}</p>}
        {extracted.groups.map((group, index) => <section key={index} aria-label={group.title}>
          <h3>{group.title}</h3>
          {group.requirements.length === 0 && group.qualifications.length === 0 && <p className={styles.hint}>뽑은 요건이 없습니다.</p>}
          {group.requirements.length > 0 && <ul>{group.requirements.map((item, row) => <li key={row}>
            <span>{item.text}</span>{' '}{item.evidence && onEvidence && <Button data-design-system className={styles.quietButton} onClick={() => onEvidence(item.evidence!)}>{`근거 p.${item.evidence.page} 열기`}</Button>}
            <Reasons reasons={requirementWarnings({ label: item.text, kind: KIND_NAMES[item.kind] }, warnings ?? [])} />
          </li>)}</ul>}
          {group.qualifications.length > 0 && <p>해당하는지 공고문에서 확인할 자격: {group.qualifications.join(', ')}</p>}
        </section>)}
        {extracted.exclusions.length > 0 && <><h3>신청 제한</h3><ul>{extracted.exclusions.map((item, index) => <li key={index}><strong>{item.title}</strong> {item.body}</li>)}</ul></>}
      </>
      : <p className={styles.hint}>{extracted === null ? '이 PDF 추출 결과에는 신청자격이 없습니다. PDF를 다시 추출해 주세요.' : pdfActions ? '아직 신청자격이 없습니다.' : '아직 신청자격이 없습니다. \'PDF로 보정\'에서 PDF를 추출하고 보정을 적용하면 만들어집니다.'}</p>)}
    {loaded && !current && afterApply && !message && !busy && <p className={styles.hint}>아직 신청자격이 없습니다.</p>}
    {content && <>
      <p className={styles.hint}>{`${live ? '사용자 화면에 반영됨' : '사용자 화면에 반영 전'} · 기준일 ${content.metadata.referenceDate}`}</p>
      <Scope title="모든 신청자에게 적용" scopeId="common" checks={content.commonChecks} content={content} warnings={warnings} numbers={numbers} busy={busy}
        message={message?.scope === 'common' ? message : null} onExclude={check => void exclude(content, 'common', check)} onEvidence={onEvidence} />
      {content.paths.map(path => <Scope key={path.id} title={path.label} scopeId={path.id} checks={path.checks} content={content} warnings={warnings} numbers={numbers} busy={busy}
        message={message?.scope === path.id ? message : null} onExclude={check => void exclude(content, path.id, check)} onEvidence={onEvidence} />)}
      <Exclusions content={content} />
    </>}
    {confirmDialog}
  </section>
}

/** 보정 적용 전 미리보기. 공급행에 잇기 전이라 신청 단위는 보이지 않고 조건을 바꿀 수 없다. */
function Converted({ content, warnings, numbers, onEvidence }: { content: Content; warnings?: string[]; numbers: NumberCheck; onEvidence?: (item: Evidence) => void }) {
  return <>
    <Scope title="모든 신청자에게 적용" scopeId="common" checks={content.commonChecks} content={content} warnings={warnings} numbers={numbers} onEvidence={onEvidence} />
    {content.paths.map(path => <Scope key={path.id} title={path.label} scopeId={path.id} checks={path.checks} content={content} warnings={warnings} numbers={numbers} onEvidence={onEvidence} />)}
    <Exclusions content={content} />
  </>
}

function Exclusions({ content }: { content: Content }) {
  const items = content.guidances.filter(item => item.kind === 'APPLICATION_EXCLUSION')
  return items.length > 0 ? <><h3>신청 제한</h3><ul>{items.map(item => <li key={item.id}><strong>{item.title}</strong> {item.body}</li>)}</ul></> : null
}

/** onExclude가 없으면 읽기 전용(미리보기)이다. */
function Scope({ title, scopeId, checks, content, warnings, numbers, busy = false, message, onExclude, onEvidence }: {
  title: string; scopeId: string; checks: Check[]; content: Content; warnings?: string[]; numbers: NumberCheck; busy?: boolean; message?: { kind: 'error' | 'notice'; text: string } | null; onExclude?: (check: Check) => void; onEvidence?: (item: Evidence) => void
}) {
  const common = scopeId === 'common'
  const path = content.paths.find(item => item.id === scopeId)
  const units = content.options.filter(option => option.pathId === scopeId)
    .map(option => `${content.supplyUnits.find(unit => unit.id === option.supplyUnitId)?.label ?? option.supplyUnitId} (${RECRUITMENT[option.recruitmentStatus] ?? option.recruitmentStatus})`)
  const qualifications = content.qualifications.filter(item => path?.qualificationIds.includes(item.id))
  const inScope = content.guidances.filter(item =>
    item.targets.some(target => common ? target.scope === 'ANNOUNCEMENT' : target.scope === 'PATH' && target.pathId === scopeId))
  const direct = inScope.filter(item => item.kind === 'REQUIRED_QUALIFICATION').flatMap(item => item.items)
  // 어느 조건의 대체 안내도 아닌 필수 확인은 판정을 막지 않고 신청 전 확인으로만 보인다.
  const fallbacks = new Set([...content.commonChecks, ...content.paths.flatMap(item => item.checks)].map(check => check.fallbackGuidanceId))
  const listed = inScope.filter(item => item.kind === 'REQUIRED_CHECK' && !fallbacks.has(item.id))
  const listedItems = listed.flatMap(item => item.items)
  function evidence(ids: string[]) {
    const item = content.evidences.find(value => ids.includes(value.id))
    return item && onEvidence ? <Button data-design-system className={styles.quietButton} onClick={() => onEvidence({ path: item.id, page: item.firstPage, quote: item.description ?? '' })}>{`근거 p.${item.firstPage} 열기`}</Button> : null
  }
  return <section aria-label={title}>
    <h3>{title}</h3>
    {message && <Message message={message} />}
    {onExclude && units.length > 0 && <p className={styles.hint}>신청 단위: {units.join(', ')}</p>}
    {checks.length === 0 && qualifications.length === 0 && direct.length === 0 && listedItems.length === 0 && <p className={styles.hint}>자동 판정 조건이 없습니다.</p>}
    {checks.length > 0 && <ul className={layout.checks}>{checks.map(check => <li key={check.id} className={layout.check}>
      <CheckRow check={check} content={content} warnings={warnings} numbers={numbers} evidenceButton={evidence(check.evidenceIds)}
        onExclude={onExclude && (() => onExclude(check))} busy={busy} />
    </li>)}</ul>}
    {qualifications.length > 0 && <p>해당하는지 공고문에서 확인할 자격: {qualifications.map(item => item.exactName).join(', ')} {evidence(qualifications.flatMap(item => item.evidenceIds))}</p>}
    {direct.length > 0 && <><p>판정하지 않고 공고문에서 확인할 조건:</p><ul>{direct.map((item, index) => <li key={index}>{item}<Reasons reasons={requirementWarnings(itemTarget(item), warnings ?? [])} /></li>)}</ul></>}
    {listedItems.length > 0 && <><p>신청 전에 확인할 자격 (판정에 넣지 않음): {evidence(listed.flatMap(item => item.evidenceIds))}</p><ul>{listedItems.map((item, index) => <li key={index}>{item}<Reasons reasons={requirementWarnings(itemTarget(item), warnings ?? [])} /></li>)}</ul></>}
  </section>
}

/**
 * 조건 한 개: 읽을 수 있는 한 묶음(기본 기준 + 가산 단계), 근거를 합친 작은 한 줄, 조건 줄 끝의 '판정에서 빼기'.
 * 원문 대조에서 확인하지 못한 점이 있으면 확인 필요로 눈에 띄게 보인다.
 */
function CheckRow({ check, content, warnings, numbers, evidenceButton, onExclude, busy }: {
  check: Check; content: Content; warnings?: string[]; numbers: NumberCheck; evidenceButton: ReactNode; onExclude?: () => void; busy: boolean
}) {
  const view = ruleView(check.rule)
  const reasons = requirementWarnings(checkTarget(check), warnings ?? [])
  const note = checkNote(check, reasons, numbers)
  const page = evidencePage(check, content)
  return <>
    <div className={layout.main}>
      <p className={layout.rule}>
        {view.label && <strong className={layout.label}>{view.label}</strong>}<span>{view.value}</span>
        {check.appliesWhen && <span className={styles.hint}>{check.rule.operator === 'AGE_RANGE' ? ' (예외 대상은 공고문에서 확인)' : ' (가산 대상은 공고문에서 확인)'}</span>}
      </p>
      {view.tiers.length > 0 && <ul className={layout.tiers}>{view.tiers.map((tier, index) => <li key={index}>{`${tier.when}: ${tier.value}`}
        {tier.doubled && <span className={layout.doubled}><strong>확인 필요</strong> 같은 조건에 기준이 둘 적혀 있어 느슨한 쪽으로 판정합니다. 공고문과 다르면 직접 수정하세요.</span>}</li>)}</ul>}
      <p className={layout.source}>
        {page === null ? <span className={styles.pendingLabel}>근거 쪽이 없어요</span> : <span>{`공고문 p.${page}`}</span>}
        {` · "${check.label}"`}{note && !note.warn && ` · ${note.text}`}{' '}{evidenceButton}
      </p>
      {note?.warn && <p className={styles.pendingLabel}><strong>확인 필요</strong> {note.text}</p>}
    </div>
    {onExclude && <Button data-design-system className={layout.exclude} disabled={busy} onClick={onExclude}
      aria-label={`판정에서 빼기: ${check.label}`}>판정에서 빼기</Button>}
  </>
}

function Message({ message }: { message: { kind: 'error' | 'notice'; text: string } }) {
  return <p role={message.kind === 'error' ? 'alert' : 'status'} className={message.kind === 'error' ? styles.warningNote : styles.hint}>{message.text}</p>
}

/** 판정에 쓰지 않는 항목(목록·직접 확인)이 왜 그렇게 됐는지(근거 쪽에서 문구를 못 찾음 등). */
function Reasons({ reasons }: { reasons: string[] }) {
  return reasons.length > 0 ? <p className={styles.pendingLabel}>{`어떻게 확인했나: ${reasons.map(unjudgedReason).join(' ')}`}</p> : null
}

function errorText(error: unknown) {
  if (error instanceof TypeError) return '신청자격 서버에 연결하지 못했습니다. 연결을 확인하고 다시 시도하세요.'
  return error instanceof Error ? error.message : '신청자격을 처리하지 못했습니다. 다시 시도해 주세요.'
}
