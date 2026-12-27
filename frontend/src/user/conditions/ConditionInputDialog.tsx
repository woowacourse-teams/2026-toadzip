import { Fragment, useEffect, useId, useLayoutEffect, useRef, useState, type FormEvent } from 'react'
import { Button } from '../../design-system/components/Button'
import { Icon } from '../../design-system/components/Icon'
import { IconButton } from '../../design-system/components/IconButton'
import { ConditionConfirmDialog } from './ConditionConfirmDialog'
import { ConditionModal } from './ConditionModal'
import { ConditionProgress } from './ConditionProgress'
import { ConditionQuestion } from './ConditionQuestion'
import { ConditionRows } from './ConditionRows'
import { answerLater, asksHousehold, carValueProblem, dropUnknownRegion, householdOf, settle } from './conditionAnswers'
import {
  draftHasAnswers,
  isAnswered,
  isFilled,
  laterQuestions,
  questionOrder,
  type ConditionDraft,
  type Question,
} from './conditionDraft'
import { FIELD_COPY, type StepNumber } from './conditionFieldCopy'
import { displayAnswer } from './conditionDisplay'
import { LockIcon, TickIcon } from './conditionIcons'
import {
  changedFrom,
  firstView,
  isOptional,
  isSkippable,
  missingMessage,
  nextLabel,
  nextView,
  partialProblems,
  partialQuestions,
  partialTitle,
  stepOf,
  submitLabel,
  type InputRequest,
  type QuestionErrors,
  type View,
} from './conditionInput'
import { questionCopy } from './conditionQuestions'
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

/** 답할 칸으로, 고르는 질문이면 제목으로 초점을 옮긴다. 자판이 올라와 있어 칸이 버튼에 가리면 보이는 자리까지 올린다. */
function focusAnswer(body: HTMLElement | null, heading: HTMLElement | null) {
  const input = body?.querySelector<HTMLElement>('[data-first-input]')
  ;(input ?? heading)?.focus({ preventScroll: true })
  input?.scrollIntoView?.({ block: 'nearest' })
}

function FullDialog({ initialDraft, editing, member, today, saving, error = null, request, onDraftChange, onSubmit, onLogin, onClose }: ConditionInputDialogProps) {
  const titleId = useId()
  const titleRef = useRef<HTMLHeadingElement>(null)
  const headingRef = useRef<HTMLHeadingElement>(null)
  const bodyRef = useRef<HTMLDivElement>(null)
  const [opened] = useState(() => firstView(request, initialDraft, { editing, today }))
  const [draft, setDraft] = useState(initialDraft)
  const [view, setView] = useState<View>(opened)
  /** 모아 본 화면에서 하나만 고치러 왔을 때, 고치기 전의 답. 처음 입력하는 중이면 null */
  const [before, setBefore] = useState<ConditionDraft | null>(editing && opened !== 'summary' ? initialDraft : null)
  /** 모아 본 화면에서 고르고 들어온 줄. 돌아오면 그 줄로 초점을 돌린다. */
  const openedRow = useRef<Question | null>(null)
  /** 바로 앞에서 답하거나 넘긴 질문 */
  const [answered, setAnswered] = useState<Question | null>(null)
  const [problem, setProblem] = useState<string | null>(null)
  const [confirm, setConfirm] = useState<'leave' | 'discard' | null>(null)
  const [refused, setRefused] = useState(0)
  const changeRef = useRef(onDraftChange)
  useEffect(() => { changeRef.current = onDraftChange })
  useEffect(() => { changeRef.current(draft, stepOf(view, draft, today)) }, [draft, view, today])

  const shownView = useRef(view)
  // 휴대폰 자판은 누른 순간에 초점을 옮겨야 뜬다.
  useLayoutEffect(() => {
    if (shownView.current === view) return
    shownView.current = view
    const row = view === 'summary' && openedRow.current ? bodyRef.current?.querySelector<HTMLElement>(`[data-condition-row="${openedRow.current}"]`) : null
    if (view === 'summary') openedRow.current = null
    if (row) {
      row.scrollIntoView?.({ block: 'center' })
      row.focus({ preventScroll: true })
      return
    }
    if (bodyRef.current) bodyRef.current.scrollTop = 0
    focusAnswer(bodyRef.current, headingRef.current)
  }, [view])

  // 확인 창이 닫히며 초점을 닫기 버튼에 돌려준 뒤, 답할 자리로 옮긴다.
  useEffect(() => {
    if (refused) focusAnswer(bodyRef.current, headingRef.current)
  }, [refused])

  const order = questionOrder(draft, today)
  const placeOf = (target: View) => (target === 'summary' ? order.length : Math.max(0, order.indexOf(target)))
  const startPlace = editing ? order.length : placeOf(opened)
  // 시·도만 고른 상태에서 뒤로 가면 앞 질문이 아니라 시·도로 돌아간다.
  const inDistricts = view === 'RESIDENCE_REGION' && draft.provinceCode !== null && draft.answers.RESIDENCE_REGION === undefined
  const previous: View | null = before ? 'summary' : view === 'summary' && editing ? null : order[placeOf(view) - 1] ?? null
  const stepsTaken = Math.max(0, (before ? order.length + 1 : placeOf(view)) - startPlace) + (inDistricts ? 1 : 0)

  const go = (target: View, next = draft, from: Question | null = null) => {
    setProblem(null)
    setAnswered(from)
    setDraft(target === 'RESIDENCE_REGION' ? dropUnknownRegion(next) : next)
    if (target === 'summary') setBefore(null)
    setView(target)
  }
  const goBack = () => {
    if (inDistricts) { setDraft({ ...draft, provinceCode: null }); return }
    // 답을 마치지 않고 돌아가면 고치기 전 답으로 되돌린다.
    if (before && view !== 'summary' && !(problemOf(view, draft) === null && nextView(view, draft, before, today) === 'summary')) go('summary', before)
    else if (previous) go(previous)
  }
  const openFromSummary = (question: Question) => { openedRow.current = question; go(question); setBefore(draft) }
  const problemOf = (question: Question, answered: ConditionDraft) => (isAnswered(question, answered) ? carValueProblem(question, answered) : problem ?? missingMessage(question))
  const finish = (question: Question, answered: ConditionDraft) => {
    const next = settle(answered, question)
    const message = problemOf(question, next)
    if (message === null) { go(nextView(question, next, before, today), next, question); return }
    setProblem(message)
    focusAnswer(bodyRef.current, headingRef.current)
  }
  /** 닫으려다 저장하기를 골랐을 때. 아직 답할 것이 있으면 저장하지 않고 그 질문을 보인다. */
  const saveEdits = () => {
    setConfirm(null)
    if (view === 'summary') { onSubmit(draft); return }
    const next = settle(draft, view)
    const message = problemOf(view, next)
    const target = message === null ? nextView(view, next, before, today) : view
    if (target !== 'summary') {
      go(target, next)
      setProblem(message ?? missingMessage(target))
      setRefused((value) => value + 1)
      return
    }
    // 저장하지 못하면 모아 본 화면에서 이유를 보고 다시 저장할 수 있다.
    go('summary', next)
    onSubmit(next)
  }
  const skip = (question: Question) => {
    const next = answerLater(draft, question)
    go(nextView(question, next, before, today), next, question)
  }
  const close = () => {
    if (!member && draftHasAnswers(draft)) { setConfirm('leave'); return }
    if (editing && changedFrom(initialDraft, draft)) { setConfirm('discard'); return }
    onClose()
  }

  return <ConditionModal variant="full" labelledBy={titleId} focusRef={titleRef} onCancel={close} stepsTaken={stepsTaken} onStepBack={goBack}>
    <div className={`${styles.head} ${styles.fullHead}`}>
      <div className={styles.top}>
        <div className={styles.titleRow}>
          {(previous || inDistricts) && <IconButton size="lg" className={styles.back} label={before ? '입력한 내용으로 돌아가기' : '이전 질문'} onClick={goBack}><Icon name="left" size={24} /></IconButton>}
          <h2 id={titleId} ref={titleRef} tabIndex={-1}>{editing ? '내 조건 수정' : '내 조건 입력'}</h2>
          {member && !editing && draftHasAnswers(draft) && <span className={styles.autosave} role="status"><TickIcon size={12} />자동 저장됨</span>}
        </div>
        <IconButton size="lg" className={styles.close} label="닫기" onClick={close}><Icon name="close" size={24} /></IconButton>
      </div>
      {view !== 'summary' && !before && <ConditionProgress question={view} draft={draft} today={today} />}
    </div>
    <div ref={bodyRef} className={styles.body}>
      {view !== 'summary' && !before && <JustAnswered question={answered} draft={draft} today={today} />}
      {view === 'summary'
        ? <Summary headingRef={headingRef} draft={draft} today={today} editing={editing} guest={!member} order={order} onOpen={openFromSummary} />
        : <QuestionForm key={view} question={view} draft={draft} today={today} problem={problem} headingRef={headingRef} label={nextLabel(view, draft, before, today)}
          onChange={setDraft} onProblem={setProblem} onFinish={(next) => finish(view, next)} onSkip={() => skip(view)} />}
      {view === order[0] && !before && !member && <p className={styles.guest}>비교 결과는 로그인한 뒤에 볼 수 있어요. 전에 저장한 조건이 있다면 <button type="button" onClick={onLogin}>먼저 로그인하기</button></p>}
    </div>
    {view === 'summary' && <div className={`${styles.foot} ${styles.column}`}>
      {error && <p className={styles.saveError} role="alert">{error}</p>}
      {!member && <p className={styles.footNote}>카카오·Google 간편 로그인 후 바로 보여 드려요. 입력한 내용도 함께 저장돼요.</p>}
      <Button size="lg" className={styles.wide} disabled={saving} onClick={() => onSubmit(draft)}>{submitLabel(request, editing, member)}</Button>
    </div>}
    {confirm === 'leave' && <ConditionConfirmDialog title="입력을 그만둘까요?" body="로그인하지 않으면 입력한 내용은 저장되지 않아요."
      cancelLabel="그만두기" confirmLabel="계속 입력하기" onCancel={onClose} onConfirm={() => setConfirm(null)} onDismiss={() => setConfirm(null)} />}
    {confirm === 'discard' && <UnsavedDialog onDiscard={onClose} onSave={saveEdits} onDismiss={() => setConfirm(null)} />}
  </ConditionModal>
}

/** 고른 답은 다음 질문이 뜨며 사라지므로 방금 한 답을 다음 질문 위에 한 줄로 남긴다. */
function JustAnswered({ question, draft, today }: { readonly question: Question | null; readonly draft: ConditionDraft; readonly today: string }) {
  const value = question && displayAnswer(question, draft, today)
  return <p className={styles.answered} role="status">{question && <>
    {value !== null && <TickIcon size={12} />}<span>{questionCopy(question, draft).label}</span>{' '}<b>{value ?? '나중에 입력'}</b>
  </>}</p>
}

function UnsavedDialog({ onDiscard, onSave, onDismiss }: { readonly onDiscard: () => void; readonly onSave: () => void; readonly onDismiss: () => void }) {
  return <ConditionConfirmDialog title="수정한 내용을 저장할까요?" body="저장하지 않고 닫으면 이번에 고친 내용은 사라져요."
    cancelLabel="저장하지 않고 닫기" confirmLabel="저장하기" onCancel={onDiscard} onConfirm={onSave} onDismiss={onDismiss} />
}

/**
 * 질문 하나. 고르는 질문은 누르면 바로 넘어가고, 쓰는 질문과 이미 답한 질문은 버튼으로 넘어간다.
 * 답이 아직 없으면 버튼을 회색으로 두되, 누르면 무엇이 빠졌는지 칸 바로 아래에 알린다.
 */
function QuestionForm({ question, draft, today, problem, label, headingRef, onChange, onProblem, onFinish, onSkip }: {
  readonly question: Question
  readonly draft: ConditionDraft
  readonly today: string
  readonly problem: string | null
  readonly label: string
  readonly headingRef: React.RefObject<HTMLHeadingElement | null>
  readonly onChange: (next: ConditionDraft) => void
  readonly onProblem: (message: string | null) => void
  readonly onFinish: (next: ConditionDraft) => void
  readonly onSkip: () => void
}) {
  const typed = ['date', 'dateEvent', 'money', 'months'].includes(FIELD_COPY[question].kind)
  const shown = settle(draft, question)
  const skippable = isSkippable(question, draft)
  // 답이 적혀 있으면 자리만 남기고 숨긴다. 위 버튼과 붙어 있어 잘못 누르면 적은 답이 지워진다.
  const laterStyle = isFilled(question, shown) ? { visibility: 'hidden' } as const : undefined
  const ready = isAnswered(question, shown)
  const submit = (event: FormEvent) => { event.preventDefault(); onFinish(draft) }
  return <form noValidate onSubmit={submit}>
    <ConditionQuestion question={question} draft={draft} error={problem} today={today} titleRef={headingRef} fresh moves onChange={onChange} onPick={onFinish} onError={onProblem}>
      {(typed || ready || skippable) && <div className={styles.actions}>
        {(typed || ready) && <Button type="submit" size="lg" aria-disabled={!ready || undefined}>{label}</Button>}
        {skippable && <button type="button" className={styles.later} style={laterStyle} onClick={onSkip}>나중에 입력할게요</button>}
      </div>}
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
  const empty = order.filter((question) => !isFilled(question, draft)).length
  return <>
    <h3 ref={headingRef} tabIndex={-1} className={styles.doneTitle}>{editing ? '고칠 항목을 골라 주세요' : '입력을 마쳤어요'}</h3>
    {!editing && <p className={styles.doneNote}>{empty > 0
      ? `비워 둔 ${empty}개가 필요한 공고는 비교 결과에 '입력 필요'로 나와요.`
      : '일부 공고만 보는 조건은 비교하면서 필요할 때 여쭤볼게요.'}</p>}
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
  const [questions, setQuestions] = useState(() => partialQuestions(requested, [], start, start, today))
  const [firstQuestions] = useState(questions)
  /** 칸에 적은 값의 오류와, 저장을 눌렀을 때 찾은 오류 */
  const [typed, setTyped] = useState<QuestionErrors>({})
  const [found, setFound] = useState<QuestionErrors>({})
  const [nothing, setNothing] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const [confirming, setConfirming] = useState(false)
  useEffect(() => {
    if (!attempt) return
    const first = bodyRef.current?.querySelector<HTMLElement>('[data-error="true"]')
    first?.scrollIntoView?.({ block: 'center' })
    ;(first?.querySelector<HTMLElement>('[data-first-input]') ?? first?.querySelector<HTMLElement>('button'))?.focus({ preventScroll: true })
  }, [attempt])
  const change = (next: ConditionDraft) => {
    setDraft(next)
    setNothing(false)
    setQuestions((shown) => partialQuestions(requested, shown, start, next, today))
    // 가족 기준이 되는 사람이 바뀌면 칸에 적던 글자를 비우므로 그 글자의 오류도 지운다.
    if (householdOf(next) !== householdOf(draft)) setTyped((current) => Object.fromEntries(Object.entries(current).filter(([question]) => !asksHousehold(question as Question))))
  }
  const setProblem = (question: Question, message: string | null) => {
    setTyped((current) => ({ ...current, [question]: message ?? undefined }))
    setFound((current) => ({ ...current, [question]: undefined }))
  }
  const unfinished = () => questions.filter((question) => ['date', 'dateEvent'].includes(FIELD_COPY[question].kind) && !isAnswered(question, draft)
    && Boolean(bodyRef.current?.querySelector<HTMLInputElement>(`[data-condition-question="${question}"] input`)?.value))
  // 화면에 골라져 있는 답까지 채운 뒤 검사한다.
  const settled = questions.reduce(settle, draft)
  const left = partialProblems({ requested, questions, start, draft: settled, typed, unfinished: [] })
  const ready = !left.nothing && Object.keys(left.errors).length === 0 && !questions.some((question) => found[question])
  const save = () => {
    const problems = partialProblems({ requested, questions, start, draft: settled, typed, unfinished: unfinished() })
    setFound(problems.errors)
    setNothing(problems.nothing)
    if (Object.keys(problems.errors).length > 0) setAttempt((value) => value + 1)
    else if (!problems.nothing) onSubmit(settled)
  }
  const close = () => {
    if (changedFrom(start, draft) || Object.values(typed).some(Boolean) || unfinished().length > 0) setConfirming(true)
    else onClose()
  }
  const brought = questions.find((question) => !firstQuestions.includes(question))
  return <ConditionModal variant="sheet" labelledBy={titleId} focusRef={titleRef} onCancel={close}>
    <div className={styles.head}>
      <div className={styles.top}>
        <div>
          <h2 id={titleId} ref={titleRef} tabIndex={-1}>{partialTitle(requested, start)}</h2>
          <p className={styles.subtitle}>{firstQuestions.filter((question) => isOptional(question, start)).length > 1 && '아는 것만 입력해도 돼요. '}{request.origin === 'detail' ? '저장하면 이 공고와 바로 다시 비교해요.' : '저장하면 공고 비교에 바로 반영돼요.'}</p>
        </div>
        <IconButton size="lg" className={styles.close} label="닫기" onClick={close}><Icon name="close" size={24} /></IconButton>
      </div>
    </div>
    <form className={styles.form} noValidate onSubmit={(event) => { event.preventDefault(); save() }}>
      <div ref={bodyRef} className={styles.body}>
        {questions.map((question) => <Fragment key={`${question}-${asksHousehold(question) && householdOf(draft)}`}>
          {question === brought && <p className={styles.brought} role="status">바꾼 답에 따라 아래 질문도 함께 답해 주세요.</p>}
          <ConditionQuestion question={question} draft={draft} today={today} error={typed[question] ?? found[question] ?? null}
            fresh={!firstQuestions.includes(question)} onChange={change} onPick={change} onError={(message) => setProblem(question, message)}>
            {!isOptional(question, start) && isSkippable(question, draft) && !isFilled(question, settle(draft, question))
              && <button type="button" className={styles.laterToggle} aria-pressed={isAnswered(question, draft)} onClick={() => { setProblem(question, null); change(answerLater(draft, question)) }}>
                {isAnswered(question, draft) && <TickIcon size={12} />}나중에 입력할게요
              </button>}
          </ConditionQuestion>
        </Fragment>)}
      </div>
      {(nothing || error) && <p className={`${styles.saveError} ${styles.saveErrorBar}`} role="alert">{nothing ? '아는 항목을 하나 이상 입력해 주세요.' : error}</p>}
      <div className={styles.foot}>
        <Button type="submit" size="lg" className={styles.wide} disabled={saving} aria-disabled={!ready || undefined}>{submitLabel(request, false, true)}</Button>
      </div>
    </form>
    {confirming && <UnsavedDialog onDiscard={onClose} onSave={() => { setConfirming(false); save() }} onDismiss={() => setConfirming(false)} />}
  </ConditionModal>
}
