import { useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import { IconButton } from '../../design-system/components/IconButton'
import { ConditionConfirmDialog } from './ConditionConfirmDialog'
import { ConditionModal } from './ConditionModal'
import { ConditionProgress } from './ConditionProgress'
import { ConditionQuestion } from './ConditionQuestion'
import { ConditionRows } from './ConditionRows'
import { dropUnknownRegion, settle } from './conditionAnswers'
import {
  LATER,
  draftHasAnswers,
  fieldsOf,
  isAnswered,
  laterQuestions,
  livesAlone,
  questionOrder,
  setAnswer,
  toProfile,
  type ConditionDraft,
  type Question,
} from './conditionDraft'
import { FIELD_COPY, type StepNumber } from './conditionFieldCopy'
import { LockIcon, TickIcon } from './conditionIcons'
import {
  firstView,
  missingMessage,
  nextView,
  partialErrors,
  partialQuestions,
  partialTitle,
  stepOf,
  submitLabel,
  unansweredQuestions,
  type InputRequest,
  type QuestionErrors,
  type View,
} from './conditionInput'
import type { ProfileField } from './conditionsModel'
import styles from './ConditionInputDialog.module.css'

export interface ConditionInputDialogProps {
  readonly request: InputRequest
  readonly initialDraft: ConditionDraft
  /** 저장된 내 조건을 고치는 중 */
  readonly editing: boolean
  readonly member: boolean
  readonly today: string
  readonly saving: boolean
  /** 저장하지 못한 이유. 창 안에서 보여 준다 */
  readonly error?: string | null
  /** step은 답하는 중인 묶음(1~3), 4는 입력을 마친 것 */
  readonly onDraftChange: (draft: ConditionDraft, step: StepNumber | 4) => void
  readonly onSubmit: (draft: ConditionDraft) => void
  readonly onLogin: () => void
  readonly onClose: () => void
}

export function ConditionInputDialog(props: ConditionInputDialogProps) {
  return props.request.mode === 'partial' ? <PartialDialog {...props} fields={props.request.fields} /> : <FullDialog {...props} />
}

function FullDialog({ initialDraft, editing, member, today, saving, error = null, request, onDraftChange, onSubmit, onLogin, onClose }: ConditionInputDialogProps) {
  const titleId = useId()
  const titleRef = useRef<HTMLHeadingElement>(null)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const bodyRef = useRef<HTMLDivElement>(null)
  const [opened] = useState(() => firstView(request, initialDraft, { editing, today }))
  const [draft, setDraft] = useState(initialDraft)
  const [view, setView] = useState<View>(opened)
  /** 모아 본 화면에서 하나만 고치러 왔을 때, 그 전부터 비어 있던 질문. 처음 입력하는 중이면 null */
  const [skipped, setSkipped] = useState<readonly Question[] | null>(() => (editing && opened !== 'summary' ? unansweredQuestions(initialDraft, today) : null))
  const [problem, setProblem] = useState<string | null>(null)
  const [confirm, setConfirm] = useState<'leave' | 'discard' | null>(null)
  const changeRef = useRef(onDraftChange)
  useEffect(() => { changeRef.current = onDraftChange })
  useEffect(() => { changeRef.current(draft, stepOf(view, draft, today)) }, [draft, view, today])

  const shownView = useRef(view)
  // 휴대폰 자판은 누른 순간에 초점을 옮겨야 뜬다.
  useLayoutEffect(() => {
    if (shownView.current === view) return
    shownView.current = view
    if (bodyRef.current) bodyRef.current.scrollTop = 0
    ;(bodyRef.current?.querySelector<HTMLElement>('[data-first-input]') ?? headingRef.current)?.focus({ preventScroll: true })
  }, [view])

  const order = questionOrder(draft, today)
  const placeOf = (target: View) => (target === 'summary' ? order.length : Math.max(0, order.indexOf(target)))
  const startPlace = editing ? order.length : placeOf(opened)
  // 시·도만 고른 상태에서 뒤로 가면 앞 질문이 아니라 시·도로 돌아간다.
  const inDistricts = view === 'RESIDENCE_REGION' && draft.provinceCode !== null && draft.answers.RESIDENCE_REGION === undefined
  const previous: View | null = skipped ? 'summary' : view === 'summary' && editing ? null : order[placeOf(view) - 1] ?? null
  const stepsTaken = Math.max(0, (skipped ? order.length + 1 : placeOf(view)) - startPlace) + (inDistricts ? 1 : 0)

  const go = (target: View, next = draft) => {
    setProblem(null)
    setDraft(target === 'RESIDENCE_REGION' ? dropUnknownRegion(next) : next)
    if (target === 'summary') setSkipped(null)
    setView(target)
  }
  const goBack = () => {
    if (inDistricts) setDraft({ ...draft, provinceCode: null })
    else if (previous) go(previous)
  }
  const openFromSummary = (question: Question) => { go(question); setSkipped(unansweredQuestions(draft, today)) }
  const finish = (question: Question, answered: ConditionDraft) => {
    const next = settle(answered, question)
    if (isAnswered(question, next)) { go(nextView(question, next, skipped, today), next); return }
    setProblem((current) => current ?? missingMessage(question))
    bodyRef.current?.querySelector<HTMLElement>('[data-first-input]')?.focus({ preventScroll: true })
  }
  const changed = () => JSON.stringify(toProfile(draft)) !== JSON.stringify(toProfile(initialDraft))
  const close = () => {
    if (!member && draftHasAnswers(draft)) { setConfirm('leave'); return }
    if (editing && changed()) { setConfirm('discard'); return }
    onClose()
  }

  return <ConditionModal variant="full" labelledBy={titleId} focusRef={titleRef} onCancel={close} stepsTaken={stepsTaken} onStepBack={goBack}>
    <div className={styles.head}>
      <div className={styles.top}>
        <div className={styles.titleRow}>
          {(previous || inDistricts) && <IconButton className={styles.back} label={skipped ? '입력한 내용으로 돌아가기' : '이전 질문'} onClick={goBack}><Icon name="left" size={24} /></IconButton>}
          <h2 id={titleId} ref={titleRef} tabIndex={-1}>{editing ? '내 조건 수정' : '내 조건 입력'}</h2>
          {member && !editing && draftHasAnswers(draft) && <span className={styles.autosave} role="status"><TickIcon size={12} />자동 저장됨</span>}
        </div>
        <IconButton label="닫기" onClick={close}><Icon name="close" size={24} /></IconButton>
      </div>
      {view !== 'summary' && !skipped && <ConditionProgress question={view} draft={draft} today={today} />}
    </div>
    <div ref={bodyRef} className={styles.body}>
      {view === 'summary'
        ? <Summary headingRef={headingRef} draft={draft} today={today} editing={editing} guest={!member} order={order} onOpen={openFromSummary} />
        : <QuestionForm key={view} question={view} draft={draft} today={today} problem={problem} headingRef={headingRef} nextLabel={skipped ? '확인' : '다음'}
          onChange={setDraft} onProblem={setProblem} onFinish={(next) => finish(view, next)} />}
      {view === order[0] && !skipped && !member && <p className={styles.guest}>비교 결과는 로그인한 뒤에 볼 수 있어요. 전에 저장한 조건이 있다면 <button type="button" onClick={onLogin}>먼저 로그인하기</button></p>}
    </div>
    {view === 'summary' && <div className={`${styles.foot} ${styles.column}`}>
      {error && <p className={styles.saveError} role="alert">{error}</p>}
      {!member && <p className={styles.footNote}>카카오·Google 간편 로그인 후 바로 보여 드려요. 입력한 내용도 함께 저장돼요.</p>}
      <Button size="lg" className={styles.wide} disabled={saving} onClick={() => onSubmit(draft)}>{submitLabel(request, editing, member)}</Button>
    </div>}
    {confirm === 'leave' && <ConditionConfirmDialog title="입력을 그만둘까요?" body="로그인하지 않으면 입력한 내용은 저장되지 않아요."
      cancelLabel="그만두기" confirmLabel="계속 입력하기" onCancel={onClose} onConfirm={() => setConfirm(null)} onDismiss={() => setConfirm(null)} />}
    {confirm === 'discard' && <ConditionConfirmDialog title="수정한 내용을 저장할까요?" body="저장하지 않고 닫으면 이번에 고친 내용은 사라져요."
      cancelLabel="저장하지 않고 닫기" confirmLabel="저장하기" onCancel={onClose} onConfirm={() => { setConfirm(null); onSubmit(draft) }} onDismiss={() => setConfirm(null)} />}
  </ConditionModal>
}

/** 질문 하나. 고르는 질문은 누르면 바로 넘어가고, 쓰는 질문과 이미 답한 질문은 버튼으로 넘어간다. */
function QuestionForm({ question, draft, today, problem, nextLabel, headingRef, onChange, onProblem, onFinish }: {
  readonly question: Question
  readonly draft: ConditionDraft
  readonly today: string
  readonly problem: string | null
  readonly nextLabel: string
  readonly headingRef: React.RefObject<HTMLHeadingElement | null>
  readonly onChange: (next: ConditionDraft) => void
  readonly onProblem: (message: string | null) => void
  readonly onFinish: (next: ConditionDraft) => void
}) {
  const typed = ['date', 'dateEvent', 'money', 'months'].includes(FIELD_COPY[question].kind)
  const skippable = fieldsOf(question, draft).every((field) => FIELD_COPY[field].skippable)
  const submit = (event: FormEvent) => { event.preventDefault(); onFinish(draft) }
  const skip = () => onFinish(fieldsOf(question, draft).reduce((next, field) => setAnswer(next, field, LATER), draft))
  return <form noValidate onSubmit={submit}>
    <ConditionQuestion question={question} draft={draft} error={problem} today={today} titleRef={headingRef} fresh onChange={onChange} onPick={onFinish} onError={onProblem}>
      {(typed || isAnswered(question, settle(draft, question))) && <Button type="submit" size="lg" className={styles.next}>{nextLabel}</Button>}
      {skippable && <button type="button" className={styles.later} onClick={skip}>나중에 입력할게요</button>}
    </ConditionQuestion>
  </form>
}

function Summary({ headingRef, draft, today, editing, guest, order, onOpen }: {
  readonly headingRef: React.RefObject<HTMLHeadingElement | null>
  readonly draft: ConditionDraft
  readonly today: string
  readonly editing: boolean
  readonly guest: boolean
  readonly order: readonly Question[]
  readonly onOpen: (question: Question) => void
}) {
  const laterId = useId()
  const later = editing ? laterQuestions(draft, today) : []
  return <>
    <h3 ref={headingRef} tabIndex={-1} className={styles.doneTitle}>{editing ? '고칠 항목을 골라 주세요' : '입력을 마쳤어요'}</h3>
    {!editing && <p className={styles.doneNote}>일부 공고만 보는 조건은 비교하면서 필요할 때 여쭤볼게요.</p>}
    <ConditionRows questions={order} draft={draft} today={today} onOpen={onOpen} />
    {later.length > 0 && <section className={styles.laterGroup} aria-labelledby={laterId}>
      <h4 id={laterId}>일부 공고만 보는 조건</h4>
      <ConditionRows questions={later} draft={draft} today={today} onOpen={onOpen} />
    </section>}
    <p className={styles.privacy}><LockIcon size={15} /><span>{guest ? '로그인해 저장하면' : '저장하면'} 입력한 정보는 내 계정에 보관돼요. 마이페이지의 내 조건 관리에서 언제든 고치거나 지울 수 있어요.</span></p>
  </>
}

function PartialDialog({ fields: requested, initialDraft, today, saving, error = null, request, onSubmit, onClose }: ConditionInputDialogProps & { readonly fields: readonly ProfileField[] }) {
  const titleId = useId()
  const titleRef = useRef<HTMLHeadingElement>(null)
  const bodyRef = useRef<HTMLDivElement>(null)
  const [start] = useState(() => (requested.includes('RESIDENCE_REGION') ? dropUnknownRegion(initialDraft) : initialDraft))
  const [draft, setDraft] = useState(start)
  const [errors, setErrors] = useState<QuestionErrors>({})
  const [attempt, setAttempt] = useState(0)
  useEffect(() => {
    if (!attempt) return
    const first = bodyRef.current?.querySelector<HTMLElement>('[data-error="true"]')
    first?.scrollIntoView?.({ block: 'center' })
    ;(first?.querySelector<HTMLElement>('[data-first-input]') ?? first?.querySelector<HTMLElement>('button'))?.focus({ preventScroll: true })
  }, [attempt])
  const questions = partialQuestions(requested, start, draft, today)
  const [firstQuestions] = useState(questions)
  const setProblem = (question: Question, message: string | null) => setErrors(({ [question]: _, ...rest }) => (message ? { ...rest, [question]: message } : rest))
  const save = () => {
    const found = partialErrors(requested, start, draft, errors, today)
    setErrors(found)
    if (Object.keys(found).length) setAttempt((value) => value + 1)
    else onSubmit(questions.reduce(settle, draft))
  }
  return <ConditionModal variant="sheet" labelledBy={titleId} focusRef={titleRef} onCancel={onClose}>
    <div className={styles.head}>
      <div className={styles.top}>
        <div>
          <h2 id={titleId} ref={titleRef} tabIndex={-1}>{partialTitle(requested, start)}</h2>
          <p className={styles.subtitle}>{firstQuestions.length > 1 && '아는 것만 입력해도 돼요. '}{request.origin === 'detail' ? '저장하면 이 공고와 바로 다시 비교해요.' : '저장하면 공고 비교에 바로 반영돼요.'}</p>
        </div>
        <IconButton label="닫기" onClick={onClose}><Icon name="close" size={24} /></IconButton>
      </div>
    </div>
    <div ref={bodyRef} className={styles.body}>
      {/* 혼자 사는지가 바뀌면 가족 기준 답을 비우므로 적던 글자도 함께 비운다. */}
      {questions.map((question) => <ConditionQuestion key={`${question}-${livesAlone(draft)}`} question={question} draft={draft} today={today} error={errors[question] ?? null}
        fresh={!firstQuestions.includes(question)} onChange={setDraft} onPick={setDraft} onError={(message) => setProblem(question, message)} />)}
    </div>
    {error && <p className={`${styles.saveError} ${styles.saveErrorBar}`} role="alert">{error}</p>}
    <div className={styles.foot}>
      <Button size="lg" variant="secondary" className={styles.cancel} onClick={onClose}>취소</Button>
      <Button size="lg" className={styles.wide} disabled={saving} onClick={save}>{submitLabel(request, false, true)}</Button>
    </div>
  </ConditionModal>
}
