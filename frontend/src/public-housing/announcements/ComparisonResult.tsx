import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import { useConditions } from '../../user/conditions/ConditionsContext'
import { FIELD_COPY } from '../../user/conditions/conditionFieldCopy'
import { withJosa } from '../../user/conditions/conditionFormat'
import { DocIcon, PencilIcon, PlusIcon, StatusMark } from '../../user/conditions/conditionIcons'
import { markOfCheck } from '../../user/conditions/conditionMarks'
import { regionLabel } from '../../user/conditions/conditionRegions'
import type { CheckView, ConditionProfile, GuidanceView, ProfileField, RequiredQualification, TypeView } from '../../user/conditions/conditionsModel'
import {
  CHECK_STATUS_LABEL,
  GUIDANCE_KIND_LABEL,
  MARK_OF_STATE,
  comparisonAnswer,
  editableFields,
  evidenceGroups,
  evidenceLabel,
  questionsFor,
  sortChecks,
  typeSummary,
  unconfirmedText,
  type TypeGroup,
} from './comparisonPresentation'
import { claimSave } from './claimSave'
import type { EvidenceTarget } from './EligibilityComparisonSection'
import styles from './ComparisonResult.module.css'

type OpenEvidence = (target: EvidenceTarget) => void

/**
 * 비교 결과. 이 공고에 지원할 수 있는지 먼저 답하고, 유형마다 까닭을 한 줄로 보인 뒤 펼쳐서 조건을 본다.
 * 다시 비교하는 동안에는 이전 판정을 보이지 않지만(groups=null), 펼친 유형과 직전 결과를 기억하도록 계속 붙어 있어야 한다.
 */
export function ComparisonResult({ announcementId, groups, unconfirmed, revision, onOpenEvidence, onBrowseMatched }: {
  readonly announcementId: string
  readonly groups: readonly TypeGroup[] | null
  /** 모집하는지 몰라 비교하지 않은 유형의 이름 */
  readonly unconfirmed: readonly string[]
  readonly revision: number
  readonly onOpenEvidence: OpenEvidence
  readonly onBrowseMatched?: () => void
}) {
  const { openInput, stored } = useConditions()
  const profile = stored?.profile
  const id = useId()
  const root = useRef<HTMLDivElement>(null)
  const answer = useMemo(() => groups && comparisonAnswer(groups, profile, unconfirmed), [groups, profile, unconfirmed])
  const [openTypes, setOpenTypes] = useState<ReadonlySet<string>>(new Set())
  const [showsAll, setShowsAll] = useState(false)
  const just = useSavedChange(root, announcementId, groups, unconfirmed, revision)

  if (!groups || !answer) return null

  // 공고 안에서 뽑는 지역이 하나면 공고 머리에 이미 적혀 있다.
  const regional = new Set(groups.flatMap((group) => group.regionCodes)).size > 1
  const detailOf = (group: TypeGroup) => <TypeDetail announcementId={announcementId} group={group} regional={regional} just={just} onOpenEvidence={onOpenEvidence} />

  return <div ref={root} className={styles.result}>
    <div className={styles.answer} data-state={answer.state} role="group" aria-labelledby={`${id}-title`} aria-describedby={`${id}-message`} tabIndex={-1}>
      <StatusMark status={MARK_OF_STATE[answer.state]} size={28} className={styles.mark} />
      <div>
        <strong id={`${id}-title`}>{answer.title}</strong>
        <p id={`${id}-message`}>{answer.message}</p>
        {answer.fields.length > 0 && <Button size="md" onClick={() => openInput({ mode: 'partial', fields: answer.fields, origin: 'detail' }, { announcementId })}>
          {answer.questions.length === 1 ? `${answer.questions[0]} 입력하기` : `${answer.questions.length}가지 한 번에 입력하기`}</Button>}
        {answer.state === 'NOT' && onBrowseMatched && <Button size="md" variant="secondary" onClick={onBrowseMatched}>나에게 맞는 다른 공고 찾기</Button>}
      </div>
    </div>
    {groups.length === 1 && detailOf(groups[0])}
    {groups.length > 1 && <TypeList groups={groups} profile={profile} detailOf={detailOf} openTypes={openTypes} showsAll={showsAll} onShowAll={() => setShowsAll(true)}
      onToggle={(key, open) => setOpenTypes((current) => {
        if (current.has(key) === open) return current
        const next = new Set(current)
        if (open) next.add(key)
        else next.delete(key)
        return next
      })} />}
    {unconfirmed.length > 0 && <p className={styles.unconfirmed}>{unconfirmedText(unconfirmed)}</p>}
  </div>
}

/** 유형이 많은 공고는 앞의 몇 개만 먼저 보인다. 지원할 수 있는 유형이 앞에 온다. */
const TYPES_SHOWN = 6
/** 모두 맞지 않으면 답에서 까닭을 이미 말했으므로 더 적게 보인다. */
const UNMATCHED_TYPES_SHOWN = 3

function TypeList({ groups, profile, detailOf, openTypes, onToggle, showsAll, onShowAll }: {
  readonly groups: readonly TypeGroup[]
  readonly profile: ConditionProfile | undefined
  readonly detailOf: (group: TypeGroup) => React.ReactNode
  readonly openTypes: ReadonlySet<string>
  readonly onToggle: (key: string, open: boolean) => void
  readonly showsAll: boolean
  readonly onShowAll: () => void
}) {
  const limit = groups[0].state === 'NOT' ? UNMATCHED_TYPES_SHOWN : TYPES_SHOWN
  // 하나만 남으면 접지 않는다.
  const shown = showsAll || groups.length <= limit + 1 ? groups : groups.slice(0, limit)
  return <>
    <ul className={styles.types} aria-label="신청 유형">
      {shown.map((group) => {
        const { status, reason } = typeSummary(group, profile)
        return <li key={group.key}><details open={openTypes.has(group.key)} onToggle={(event) => {
          // 안쪽 '신청 불가능한 특수 경우'를 펼친 것은 세지 않는다.
          if (event.target === event.currentTarget) onToggle(group.key, event.currentTarget.open)
        }}>
          <summary data-type={group.key}>
            <StatusMark status={MARK_OF_STATE[group.state]} size={20} className={styles.mark} />
            <span className={styles.typeText}><strong>{group.name}</strong><span><b>{status}</b>{reason && ` · ${reason}`}</span></span>
            <Icon name="down" size={18} className={styles.chevron} />
          </summary>
          {detailOf(group)}
        </details></li>
      })}
    </ul>
    {shown.length < groups.length && <button type="button" className={styles.more} onClick={onShowAll}>유형 {groups.length - shown.length}개 더 보기<Icon name="down" size={18} /></button>}
  </>
}

/**
 * 이 공고에서 항목을 채우거나 고친 뒤, 무엇이 바뀌었는지 알린다. 바뀐 조건은 6초 동안 표시한다.
 * 결과가 새로 그려지며 누른 단추가 사라지므로, 갈 곳을 잃은 초점은 바뀐 유형이나 답으로 옮긴다.
 */
function useSavedChange(root: React.RefObject<HTMLElement | null>, announcementId: string, groups: readonly TypeGroup[] | null, unconfirmed: readonly string[], revision: number) {
  const { lastSave, notify, stored } = useConditions()
  const profile = stored?.profile
  const previous = useRef<{ revision: number; checks: Map<string, string>; types: Map<string, string> } | null>(null)
  const [just, setJust] = useState<ReadonlySet<string>>(new Set())
  // 새 결과와 바뀐 표시를 한 번에 그린다.
  useLayoutEffect(() => {
    if (!groups) return
    const before = previous.current
    const checks = new Map(groups.flatMap((group) => group.type.checks.map((check) => [`${group.key}:${check.id}`, check.status] as const)))
    previous.current = { revision, checks, types: new Map(groups.map((group) => [group.key, group.state])) }
    // 저장 바로 뒤에는 재판정 중이라 결과가 없을 수 있어, 저장한 뒤 처음 받은 결과에 한 번만 반응한다.
    if (!lastSave || revision < lastSave.revision || before && before.revision >= lastSave.revision) return
    const changed = groups.filter((group) => before?.types.has(group.key) && before.types.get(group.key) !== group.state)
    if (before && lastSave.kind === 'partial') {
      setJust(new Set([...checks].filter(([key, status]) => before.checks.has(key) && before.checks.get(key) !== status).map(([key]) => key)))
    }
    if (lastSave.origin !== 'detail' || lastSave.announcementId !== announcementId || !claimSave(lastSave)) return
    if (before && lastSave.kind === 'partial') {
      const saved = questionsFor(lastSave.fields, profile)
      const label = saved.length === 1 ? saved[0] : '추가 정보'
      notify([`${withJosa(label, '을/를')} 저장했어요`, changedText(groups, changed, profile, unconfirmed)].filter(Boolean).join(' · '))
    }
    if (document.activeElement !== document.body) return
    const rows = [...root.current?.querySelectorAll<HTMLElement>('summary[data-type]') ?? []]
    const target = rows.find((row) => row.dataset.type === changed[0]?.key) ?? root.current?.querySelector<HTMLElement>('[tabindex="-1"]')
    target?.focus({ preventScroll: true })
  }, [root, announcementId, groups, revision, lastSave, notify, profile, unconfirmed])
  useEffect(() => {
    if (!just.size) return
    const timer = setTimeout(() => setJust(new Set()), 6000)
    return () => clearTimeout(timer)
  }, [just])
  return just
}

/** 방금 입력으로 결과가 바뀐 유형만 말한다. 전부터 맞던 유형을 말하면 입력 덕분에 맞게 된 것처럼 들린다. */
function changedText(groups: readonly TypeGroup[], changed: readonly TypeGroup[], profile: ConditionProfile | undefined, unconfirmed: readonly string[]) {
  if (!changed.length) return ''
  if (groups.length === 1) return comparisonAnswer(groups, profile, unconfirmed).title
  return changed.length === 1 ? `${changed[0].name}: ${typeSummary(changed[0]).status}` : `${changed.length}개 유형의 결과가 바뀌었어요`
}

function TypeDetail({ announcementId, group, regional, just, onOpenEvidence }: {
  readonly announcementId: string
  readonly group: TypeGroup
  readonly regional: boolean
  readonly just: ReadonlySet<string>
  readonly onOpenEvidence: OpenEvidence
}) {
  const { type, name, key, units, regionCodes } = group
  const checks = sortChecks(type.checks)
  const unmet = checks.filter((check) => check.status === 'NOT_SATISFIED')
  const row = (check: CheckView) => <CheckRow key={check.id} announcementId={announcementId} check={check} just={just.has(`${key}:${check.id}`)} />
  return <div className={styles.detail}>
    <ul className={styles.checks} aria-label={`${name} 항목별 비교`}>
      {unmet.map(row)}
      {type.qualifications?.map((qualification) => <QualificationRow key={qualification.title} qualification={qualification} />)}
      {checks.slice(unmet.length).map(row)}
    </ul>
    <EvidenceList type={type} onOpen={onOpenEvidence} />
    {(units.length > 0 || regional && regionCodes.length > 0) && <dl className={styles.supply}>
      {units.length > 0 && <div><dt>모집 주택형</dt><dd><Units units={units} /></dd></div>}
      {regional && regionCodes.length > 0 && <div><dt>모집 지역</dt><dd>{regionCodes.map(regionLabel).join(', ')}</dd></div>}
    </dl>}
    {type.guidances.length > 0 && <section className={styles.guidances}>
      <h4>신청 전 직접 확인할 것</h4>
      <ul>{type.guidances.map((guidance, index) => <Guidance key={`${index}:${guidance.kind}:${guidance.title}`} guidance={guidance} onOpen={onOpenEvidence} />)}</ul>
    </section>}
    {Boolean(type.exclusions?.length) && <details className={styles.exclusions}>
      <summary>{GUIDANCE_KIND_LABEL.APPLICATION_EXCLUSION}<Icon name="down" size={18} className={styles.chevron} /></summary>
      <ul>{type.exclusions?.map((guidance) => <Guidance key={guidance.title} guidance={guidance} onOpen={onOpenEvidence} />)}</ul>
    </details>}
  </div>
}

const UNITS_SHOWN = 8

/** 주택형이 백 개가 넘는 공고도 있어 앞부분만 먼저 보인다. */
function Units({ units }: { readonly units: readonly string[] }) {
  const [showsAll, setShowsAll] = useState(false)
  if (showsAll || units.length <= UNITS_SHOWN + 2) return units.join(', ')
  return <>{units.slice(0, UNITS_SHOWN).join(', ')} <button type="button" className={styles.link} onClick={() => setShowsAll(true)}>외 {units.length - UNITS_SHOWN}개 모두 보기</button></>
}

/** 이보다 긴 내 값은 오른쪽 칸에서 여러 줄로 꺾여 기준 글을 밀어내므로 기준 아래에 적는다. */
const SIDE_VALUE_LENGTH = 14
/** 이보다 긴 기준은 오른쪽 칸과 나란히 두면 좁게 꺾이므로 그 아래에서 폭을 다 쓴다. */
const SIDE_CRITERION_LENGTH = 40

function CheckRow({ announcementId, check, just }: { readonly announcementId: string; readonly check: CheckView; readonly just: boolean }) {
  const { openInput, stored } = useConditions()
  const editable = editableFields(stored?.profile, check.fields)
  // '또는'으로 묶인 조건은 갈래마다 같은 값을 되풀이한다.
  const mine = check.mine && [...new Set(check.mine.split(' · '))].join(' · ')
  const beside = mine && mine.length <= SIDE_VALUE_LENGTH ? mine : null
  const criterion = `기준 ${check.criterion}${check.basis ? ` (${check.basis})` : ''}`
  const field = check.fields[0]
  // 묶음 조건은 여러 항목을 함께 열므로 항목 이름 대신 줄 이름으로 부른다.
  const name = field && check.fields.length === 1 ? FIELD_COPY[field].label : check.label
  const side = check.status === 'NOT_SATISFIED' && editable.length > 0
    ? <button type="button" className={styles.editChip} aria-label={`${name} 수정${mine ? `, 지금 값 ${mine}` : ''}`}
      onClick={() => openFix(openInput, editable, announcementId)}>{beside ?? '수정하기'}<PencilIcon size={14} /></button>
    : check.status === 'INPUT_NEEDED' && editable.length > 0
    ? <button type="button" className={styles.editChip} aria-label={`${name} 입력하기`}
      onClick={() => openInput({ mode: 'partial', fields: editable, origin: 'detail' }, { announcementId })}>입력하기<PlusIcon size={14} /></button>
    : (check.status === 'SATISFIED' || check.status === 'NOT_SATISFIED') && beside ? <b className={styles.mine}>{beside}</b>
    : null
  return <li className={styles.check} data-just={just || undefined} data-wide={criterion.length > SIDE_CRITERION_LENGTH || undefined}>
    <StatusMark status={markOfCheck(check.status)} size={20} label={CHECK_STATUS_LABEL[check.status]} className={styles.mark} />
    <div className={styles.main}>
      <div className={styles.top}><strong>{check.label}</strong>{just && <span className={styles.justTag}>방금 확인했어요</span>}</div>
      <p>{criterion}</p>
      {mine && !beside && (check.status === 'SATISFIED' || check.status === 'NOT_SATISFIED') && <p className={styles.ownValue}>내 정보 {mine}</p>}
    </div>
    {side}
  </li>
}

function openFix(openInput: ReturnType<typeof useConditions>['openInput'], fields: readonly ProfileField[], announcementId: string) {
  // 가족 형태는 뒤 질문이 모두 바뀌므로 전체 입력을 가족 형태부터 연다.
  if (fields.includes('FAMILY_TYPE')) openInput({ mode: 'full', step: 3, origin: 'detail' }, { announcementId })
  else openInput({ mode: 'partial', fields, origin: 'detail' }, { announcementId })
}

/** 서비스가 묻지 않는 법정 자격. 가족 형태 같은 입력으로 충족했다고 추정하지 않고 직접 확인하게 한다. */
function QualificationRow({ qualification }: { readonly qualification: RequiredQualification }) {
  return <li className={styles.check}>
    <StatusMark status="tri" size={20} label={CHECK_STATUS_LABEL.DIRECT_CHECK_REQUIRED} className={styles.mark} />
    <div className={styles.main}>
      <div className={styles.top}><strong>{qualification.title}</strong></div>
      <p>{qualification.body}</p>
      {qualification.items.length > 0 && <p>{qualification.items.join(', ')}</p>}
    </div>
  </li>
}

function EvidenceList({ type, onOpen }: { readonly type: TypeView; readonly onOpen: OpenEvidence }) {
  const groups = evidenceGroups(type)
  if (!groups.length) return null
  return <ul className={styles.evidences} aria-label="공고문 근거">
    {groups.map(({ evidence, labels }) => <li key={`${evidence.fileName ?? ''}:${evidenceLabel(evidence)}`}>
      <EvidenceLink evidence={evidence} label={labels[0]} onOpen={onOpen} />{groups.length > 1 && <span>{labels.join(', ')}</span>}
    </li>)}
  </ul>
}

function EvidenceLink({ evidence, label, onOpen }: EvidenceTarget & { readonly onOpen: OpenEvidence }) {
  const text = evidenceLabel(evidence)
  return <button type="button" className={styles.evidence} aria-label={`근거 공고문 ${text} 열기`} onClick={() => onOpen({ evidence, label })}>
    <DocIcon size={14} />공고문 {text}
  </button>
}

/** 공고문에서 옮긴 자격 목록에 서버가 붙이는 제목. 묶음 제목과 뜻이 같아 목록만 보인다. */
const LISTED_QUALIFICATIONS = '신청 전에 확인할 자격'

function Guidance({ guidance, onOpen }: { readonly guidance: GuidanceView; readonly onOpen: OpenEvidence }) {
  // '신청 전 확인'은 묶음 제목과 같은 말이라 되풀이하지 않는다.
  const kind = guidance.kind === 'REQUIRED_CHECK' || guidance.kind === 'APPLICATION_EXCLUSION' ? null : GUIDANCE_KIND_LABEL[guidance.kind]
  return <li>
    {guidance.title !== LISTED_QUALIFICATIONS && <>
      <strong>{guidance.title}{kind && <span className={styles.kind}>{kind}</span>}</strong>
      <p>{guidance.body}</p>
    </>}
    {guidance.items.length > 0 && <ul>{guidance.items.map((item) => <li key={item}>{item}</li>)}</ul>}
    {guidance.evidence && <EvidenceLink evidence={guidance.evidence} label={guidance.title} onOpen={onOpen} />}
  </li>
}
