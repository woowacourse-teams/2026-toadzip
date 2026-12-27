import { useEffect, useId, useLayoutEffect, useRef, useState, type ChangeEvent, type ReactNode, type RefObject } from 'react'
import { Icon } from '../../design-system/components/Icon'
import {
  answer,
  answerChildren,
  answerOwner,
  answerSituation,
  childrenOf,
  ownerOf,
  shownAnswer,
  situationOf,
  type Owner,
  type OwnerQuestion,
  type Situation,
} from './conditionAnswers'
import { NOT_APPLICABLE, isAnswered, isCouple, isDateEvent, livesAlone, setAnswer, validateDate, type ConditionDraft, type Question } from './conditionDraft'
import { FAMILY_TYPE_COPY, FIELD_COPY } from './conditionFieldCopy'
import { ageAt, formatAge, formatDigitsAsDate, formatDots, formatWon } from './conditionFormat'
import { missingMessage } from './conditionInput'
import { moneyLabel, questionCopy } from './conditionQuestions'
import { districtOptions, provinceOptions, shortProvinceName } from './conditionRegions'
import type { DateEventKind, FamilyType } from './conditionsModel'
import styles from './ConditionQuestion.module.css'

export interface ConditionQuestionProps {
  readonly question: Question
  readonly draft: ConditionDraft
  readonly error: string | null
  readonly today: string
  readonly titleRef?: RefObject<HTMLHeadingElement | null>
  /** 새로 나타난 질문 */
  readonly fresh?: boolean
  /** 고르면 바로 다음 질문으로 넘어가는지 */
  readonly moves?: boolean
  /** 값이 바뀔 때마다 */
  readonly onChange: (next: ConditionDraft) => void
  /** 하나를 골라 답이 끝났을 때 */
  readonly onPick: (next: ConditionDraft) => void
  readonly onError: (message: string | null) => void
  /** 답 바로 아래에 놓을 버튼 */
  readonly children?: ReactNode
}

/** 금액을 치는 동안에는 오류를 미루고, 이만큼 멈추거나 칸을 떠나면 보인다. */
const TYPING_PAUSE = 700

export function ConditionQuestion({ question, draft, error, today, titleRef, fresh = false, moves = false, onChange, onPick, onError, children }: ConditionQuestionProps) {
  const id = useId()
  const [held, setHeld] = useState<string | null>(null)
  useEffect(() => {
    if (held === null) return
    const timer = setTimeout(() => setHeld(null), TYPING_PAUSE)
    return () => clearTimeout(timer)
  }, [held])
  const shownError = error === held ? null : error
  const copy = questionCopy(question, draft)
  const describedBy = [copy.help && `${id}-help`, shownError && `${id}-error`].filter(Boolean).join(' ') || undefined
  const message = shownError && <p id={`${id}-error`} className={styles.error} role="alert">{shownError}</p>
  // 읽어 주는 줄이 있는 칸은 그 자리에 오류를 보인다. 칸을 떠나며 버튼을 누를 때 버튼이 밀려 빗나가지 않게 한다.
  const reads = ['money', 'date', 'dateEvent'].includes(FIELD_COPY[question].kind)
  const props: ControlProps = {
    question, draft, today, titleId: id, describedBy, invalid: Boolean(shownError), message: reads ? message : null, moves,
    onChange: (next) => { onError(null); onChange(next) },
    onPick: (next) => { onError(null); onPick(next) },
    onError,
    onHoldError: setHeld,
  }
  return <section data-condition-question={question} data-error={shownError ? 'true' : undefined} className={fresh ? `${styles.question} ${styles.fresh}` : styles.question}>
    <h3 id={id} ref={titleRef} tabIndex={-1} className={styles.title}>{copy.title}</h3>
    {copy.help && <p id={`${id}-help`} className={styles.help}>{copy.help}</p>}
    <div className={styles.control}><Control {...props} /></div>
    {!reads && message}
    {copy.note && <p className={styles.note}>{copy.note}</p>}
    {children}
  </section>
}

interface ControlProps {
  readonly question: Question
  readonly draft: ConditionDraft
  readonly today: string
  readonly titleId: string
  readonly describedBy: string | undefined
  readonly invalid: boolean
  /** 읽어 주는 줄 자리에 보일 오류 */
  readonly message: ReactNode
  readonly moves: boolean
  readonly onChange: (next: ConditionDraft) => void
  readonly onPick: (next: ConditionDraft) => void
  readonly onError: (message: string | null) => void
  /** 아직 치는 중이라 보이지 않을 오류. null이면 바로 보인다. */
  readonly onHoldError: (message: string | null) => void
}

function Control(props: ControlProps) {
  const { question } = props
  if (question === 'IS_UNIVERSITY_STUDENT') return <SituationControl {...props} />
  if (question === 'FAMILY_OWNS_HOUSE' || question === 'FAMILY_OWNS_CAR') return <OwnerControl {...props} question={question} />
  switch (FIELD_COPY[question].kind) {
    case 'bool': return <BoolControl {...props} />
    case 'familyType': return <FamilyTypeControl {...props} />
    case 'date': return <DateControl {...props} />
    case 'dateEvent': return <DateEventControl {...props} />
    case 'region': return <RegionControl {...props} />
    case 'money': return <MoneyControl {...props} />
    case 'months': return <MonthsControl {...props} />
    case 'count': return <CountControl {...props} />
  }
}

interface Option<T> {
  readonly value: T
  readonly label: string
  readonly description?: string
}

function Choices<T extends string | number | boolean>({ options, selected, layout, moves = false, onSelect, ...group }: {
  readonly options: readonly Option<T>[]
  readonly selected: T | null
  /** segment: 답이 아니라 아래 칸을 어떻게 적을지 고르는 것 */
  readonly layout: 'list' | 'grid' | 'segment'
  readonly moves?: boolean
  readonly onSelect: (value: T) => void
  readonly 'aria-labelledby'?: string
  readonly 'aria-label'?: string
  readonly 'aria-describedby'?: string
}) {
  return <div role="group" {...group} className={styles[layout]}>
    {options.map(({ value, label, description }) => <button key={String(value)} type="button" className={styles.option} aria-pressed={selected === value}
      // 두 번 누른 뒤쪽 클릭은 방금 나타난 다음 질문에 떨어지므로 답으로 받지 않는다.
      onClick={(event) => { if (event.detail < 2) onSelect(value) }}>
      <span>{label}</span>{description && <small>{description}</small>}{moves && <Icon name="right" size={18} />}
    </button>)}
  </div>
}

const groupLabel = ({ titleId, describedBy }: ControlProps) => ({ 'aria-labelledby': titleId, 'aria-describedby': describedBy })

/** 칸에 적기 시작해도 사라지지 않게 칸 바로 위에 두는 이름. 화면을 읽어 줄 때는 질문과 이어 읽는다. `aside`는 적을 값이 없을 때 누르는 버튼이다. */
function FieldLabel({ titleId, aside, children }: { readonly titleId: string; readonly aside?: ReactNode; readonly children: ReactNode }) {
  return <div className={styles.labelRow}><label id={`${titleId}-label`} htmlFor={`${titleId}-input`} className={styles.label}>{children}</label>{aside}</div>
}

const fieldProps = ({ titleId, describedBy, invalid }: Pick<ControlProps, 'titleId' | 'describedBy' | 'invalid'>) => ({
  id: `${titleId}-input`, 'aria-labelledby': `${titleId} ${titleId}-label`, 'aria-describedby': describedBy, 'aria-invalid': invalid || undefined,
})

const SITUATIONS: readonly Option<Situation>[] = [
  { value: 'student', label: '대학생이에요', description: '휴학생·졸업 예정자를 인정하는지는 공고마다 달라요' },
  { value: 'seeker', label: '취업을 준비하고 있어요', description: '학교를 졸업·중퇴한 지 2년 이내이고 지금 소득 활동을 하지 않아요' },
  { value: 'none', label: '둘 다 아니에요' },
]

function SituationControl(props: ControlProps) {
  return <Choices layout="list" options={SITUATIONS} moves={props.moves} selected={situationOf(props.draft)} {...groupLabel(props)}
    onSelect={(value) => props.onPick(answerSituation(props.draft, value))} />
}

const OWNERS: readonly Option<Owner>[] = [
  { value: 'none', label: '아무도 없어요' },
  { value: 'me', label: '나에게 있어요' },
  { value: 'others', label: '다른 가족에게만 있어요' },
]
const OWNERS_ALONE: readonly Option<Owner>[] = [{ value: 'none', label: '없어요' }, { value: 'me', label: '있어요' }]

function OwnerControl(props: ControlProps & { readonly question: OwnerQuestion }) {
  const { question, draft } = props
  return <Choices layout="list" options={livesAlone(draft) ? OWNERS_ALONE : OWNERS} moves={props.moves} selected={ownerOf(draft, question)} {...groupLabel(props)}
    onSelect={(owner) => props.onPick(answerOwner(draft, question, owner))} />
}

function BoolControl(props: ControlProps) {
  const value = shownAnswer(props.draft, props.question)
  return <Choices layout="list" options={[{ value: true, label: '예' }, { value: false, label: '아니요' }]} moves={props.moves} selected={typeof value === 'boolean' ? value : null} {...groupLabel(props)}
    onSelect={(next) => props.onPick(answer(props.draft, props.question, next))} />
}

const FAMILY_TYPES = (Object.keys(FAMILY_TYPE_COPY) as FamilyType[]).map((value) => ({ value, ...FAMILY_TYPE_COPY[value] }))

function FamilyTypeControl(props: ControlProps) {
  return <Choices layout="list" options={FAMILY_TYPES} moves={props.moves} selected={(props.draft.answers.FAMILY_TYPE as FamilyType | undefined) ?? null} {...groupLabel(props)}
    onSelect={(value) => props.onPick(answer(props.draft, 'FAMILY_TYPE', value))} />
}

/** 자주 나오는 수는 눌러서 고르고, 그보다 많으면 한 명씩 더한다. */
function CountControl(props: ControlProps) {
  const { question, draft, titleId } = props
  const children = question === 'CHILDREN_COUNT_INCLUDING_FETUS'
  const most = children ? 4 : 6
  const saved = children ? childrenOf(draft) : shownAnswer(draft, question)
  const count = typeof saved === 'number' ? saved : null
  const write = (next: number) => children ? answerChildren(draft, next) : answer(draft, question, next)
  const options: Option<number>[] = []
  if (children && draft.answers.FAMILY_TYPE === 'COUPLE_OR_ENGAGED') options.push({ value: 0, label: '없어요' })
  // 부부의 가족 수에는 배우자가 들어가 2명부터다.
  for (let n = !children && isCouple(draft) ? 2 : 1; n < most; n += 1) options.push({ value: n, label: !children && n === 1 ? '나 혼자' : `${n}명` })
  options.push({ value: most, label: `${most}명 이상` })
  return <>
    <Choices layout="grid" options={options} selected={count === null ? null : Math.min(count, most)} {...groupLabel(props)}
      onSelect={(next) => next === most ? props.onChange(write(Math.max(count ?? 0, most))) : props.onPick(write(next))} />
    {count !== null && count >= most && <div className={styles.stepper} role="group" aria-labelledby={titleId}>
      <button type="button" aria-label="한 명 줄이기" disabled={count <= most} onClick={() => props.onChange(write(count - 1))}>−</button>
      <output>{count}명</output>
      <button type="button" aria-label="한 명 늘리기" disabled={count >= 100} onClick={() => props.onChange(write(count + 1))}>+</button>
    </div>}
  </>
}

function toIso(text: string): string | null {
  const digits = text.replace(/\D/g, '')
  return digits.length === 8 ? `${digits.slice(0, 4)}-${digits.slice(4, 6)}-${digits.slice(6)}` : null
}

/** 숫자 사이에 점을 넣는다. 가운데를 고쳐도 커서는 고치던 숫자 옆에 남는다. */
function DateInput({ value, example, onType, onLeave, label, aside, ...props }: { readonly value: string; readonly example: string | undefined; readonly onType: (text: string) => void; readonly onLeave: () => void; readonly label: string | undefined; readonly aside?: ReactNode } & Pick<ControlProps, 'titleId' | 'describedBy' | 'invalid'>) {
  const inputRef = useRef<HTMLInputElement>(null)
  const [caret, setCaret] = useState<{ readonly digitsBefore: number } | null>(null)
  useLayoutEffect(() => {
    const input = inputRef.current
    if (!caret || !input) return
    let position = 0
    for (let seen = 0; position < input.value.length && seen < caret.digitsBefore; position += 1) if (input.value[position] !== '.') seen += 1
    input.setSelectionRange(position, position)
  }, [caret])
  const change = (event: ChangeEvent<HTMLInputElement>) => {
    const { value: raw, selectionStart } = event.target
    let digits = raw.replace(/\D/g, '')
    let digitsBefore = raw.slice(0, selectionStart ?? raw.length).replace(/\D/g, '').length
    // 점만 지웠으면 그 앞 숫자를 지우려던 것이다.
    if (raw.length < value.length && digits === value.replace(/\D/g, '') && digitsBefore > 0) {
      digits = digits.slice(0, digitsBefore - 1) + digits.slice(digitsBefore)
      digitsBefore -= 1
    }
    onType(formatDigitsAsDate(digits.slice(0, 8)))
    setCaret({ digitsBefore })
  }
  return <>
    <FieldLabel titleId={props.titleId} aside={aside}>{label}</FieldLabel>
    <input ref={inputRef} data-first-input className={styles.input} inputMode="numeric" autoComplete="off" placeholder={`예) ${example}`} maxLength={10} value={value}
      {...fieldProps(props)} onChange={change} onBlur={onLeave} />
  </>
}

/** 적은 값을 사람 말로 읽어 주는 줄. 비어 있을 때도 자리를 지키고, 오류가 나면 그 자리에 오류를 보인다. */
function Reading({ message, children }: { readonly message: ReactNode; readonly children: ReactNode }) {
  return <div className={styles.reading}><span aria-live="polite">{message ? null : children}</span>{message}</div>
}

function ageReading(birth: string, today: string): string {
  const age = ageAt(birth, today)
  const target = age >= 65 ? '고령자' : age <= 39 ? '청년' : null
  return target ? `${formatAge(birth, today)} · ${target} 공고도 함께 비교해 드려요` : formatAge(birth, today)
}

/** 날짜를 적다 만 채 칸을 떠나면 알린다. 빈칸은 모르는 것일 수 있어 두고, 넘기려 할 때 알린다. */
function leaveDate({ question, draft, onError }: ControlProps, text: string) {
  if (text && !toIso(text) && !isAnswered(question, draft)) onError(missingMessage(question))
}

function DateControl(props: ControlProps) {
  const { question, draft, today, onChange, onError } = props
  const { example, inputLabel, notApplicableLabel } = FIELD_COPY[question]
  const saved = shownAnswer(draft, question)
  const date = typeof saved === 'string' && toIso(saved) ? saved : null
  const [text, setText] = useState(() => (date ? formatDots(date) : ''))
  const type = (next: string) => {
    setText(next)
    const iso = toIso(next)
    const message = iso && validateDate(question, iso, null, today)
    onChange(answer(draft, question, iso && !message ? iso : undefined))
    if (message) onError(message)
  }
  return <>
    <DateInput {...props} label={inputLabel} value={text} example={example} onType={type} onLeave={() => leaveDate(props, text)}
      aside={notApplicableLabel && <Shortcut pressed={saved === NOT_APPLICABLE} onClick={() => { setText(''); props.onPick(answer(draft, question, NOT_APPLICABLE)) }}>{notApplicableLabel}</Shortcut>} />
    <Reading message={props.message}>{question === 'BIRTH_DATE' && date ? ageReading(date, today) : null}</Reading>
  </>
}

function Shortcut({ pressed, onClick, children }: { readonly pressed: boolean; readonly onClick: () => void; readonly children: ReactNode }) {
  return <button type="button" className={styles.shortcut} aria-pressed={pressed} onClick={onClick}>{children}</button>
}

const EVENT_DATE_LABEL: Record<DateEventKind, string> = { REGISTERED: '혼인신고일', PLANNED: '혼인신고 예정일', BORN: '막내 생년월일', EXPECTED: '출산 예정일' }

function eventReading({ kind, date }: { readonly kind: DateEventKind; readonly date: string }, today: string): string | null {
  if (kind === 'REGISTERED') return `혼인 ${ageAt(date, today) + 1}년 차`
  return kind === 'BORN' ? formatAge(date, today) : null
}

function DateEventControl(props: ControlProps) {
  const { question, draft, today, onChange, onError } = props
  const { example, kinds = [] } = FIELD_COPY[question]
  const saved = shownAnswer(draft, question)
  const current = isDateEvent(saved) ? saved : null
  const [text, setText] = useState(() => (current ? formatDots(current.date) : ''))
  const [picked, setPicked] = useState<DateEventKind | null>(current?.kind ?? null)
  const [[past], [future]] = kinds
  const kindOf = (iso: string | null) => (iso && iso > today ? future : past)
  // 직접 고르지 않았으면 날짜가 지났는지로 정한다.
  const kind = picked ?? kindOf(toIso(text))
  const write = (nextText: string, nextPicked: DateEventKind | null) => {
    const iso = toIso(nextText)
    const nextKind = nextPicked ?? kindOf(iso)
    const message = iso && validateDate(question, iso, nextKind, today)
    onChange(answer(draft, question, iso && !message ? { kind: nextKind, date: iso } : undefined))
    if (message) onError(message)
  }
  return <>
    <Choices layout="segment" options={kinds.map(([value, label]) => ({ value, label }))} selected={kind} aria-label="날짜 종류"
      onSelect={(next) => { setPicked(next); write(text, next) }} />
    <DateInput {...props} label={`${EVENT_DATE_LABEL[kind]} 8자리`} value={text} example={example} onType={(next) => { setText(next); write(next, picked) }} onLeave={() => leaveDate(props, text)} />
    <Reading message={props.message}>{current && eventReading(current, today)}</Reading>
  </>
}

/** 연봉으로 적으면 12로 나눠 만원 단위로 맞춘 한 달 금액을 저장한다. */
function toWon(digits: string, yearly: boolean): number {
  return (yearly ? Math.round(Number(digits) / 12) : Number(digits)) * 10_000
}

/** 공공임대를 신청하는 사람에게 나올 수 없는 금액. 만원 칸에 원 단위로 적은 것으로 본다. */
const TOO_MUCH = { monthly: 1_000_000_000, total: 10_000_000_000 } as const

function unitMessage(digits: string): string {
  const won = Number(digits)
  return won % 10_000 === 0 ? `${won.toLocaleString('ko-KR')}원이면 ${(won / 10_000).toLocaleString('ko-KR')}이라고 적어 주세요.` : '만원 단위로 적어 주세요.'
}

function MoneyControl(props: ControlProps) {
  const { question, draft, onChange, onPick, onError, onHoldError } = props
  const { monthly = false, example, zeroLabel } = FIELD_COPY[question]
  const saved = shownAnswer(draft, question)
  const won = typeof saved === 'number' ? saved : null
  const [text, setText] = useState(() => (won ? String(won / 10_000) : ''))
  const [yearly, setYearly] = useState(false)
  const write = (digits: string, perYear: boolean) => {
    const amount = digits ? toWon(digits, perYear) : undefined
    const tooMuch = amount !== undefined && amount >= (monthly ? TOO_MUCH.monthly : TOO_MUCH.total)
    onChange(answer(draft, question, tooMuch ? undefined : amount))
    if (tooMuch) onError(unitMessage(digits))
  }
  const type = (next: string) => {
    const digits = next.replace(/\D/g, '').replace(/^0+(?=\d)/, '')
    setText(digits)
    onHoldError(unitMessage(digits))
    write(digits, yearly)
  }
  const measure = (next: boolean) => {
    setYearly(next)
    if (text) write(text, next)
  }
  const sample = Number(example) * (yearly ? 12 : 1)
  return <>
    {monthly && <Choices layout="segment" options={[{ value: false, label: '한 달 금액' }, { value: true, label: '연봉' }]} selected={yearly} aria-label="금액 단위" onSelect={measure} />}
    <FieldLabel titleId={props.titleId} aside={zeroLabel && <Shortcut pressed={won === 0} onClick={() => { setText(''); onPick(answer(draft, question, 0)) }}>{zeroLabel}</Shortcut>}>{moneyLabel(question, draft, yearly)}</FieldLabel>
    <div className={styles.money}>
      <input data-first-input className={styles.input} inputMode="numeric" autoComplete="off" placeholder={`예) ${sample}${sample >= 10_000 ? ` (${formatWon(sample * 10_000)})` : ''}`} maxLength={13} value={text}
        {...fieldProps(props)} onChange={(event) => type(event.target.value)} onBlur={() => onHoldError(null)} />
      <span className={styles.unit}>만원</span>
    </div>
    <Reading message={props.message}>{won ? `${monthly ? '월 ' : ''}${formatWon(won)}` : null}</Reading>
  </>
}

const MOST_MONTHS = 1800

function MonthsControl(props: ControlProps) {
  const { question, draft, describedBy, invalid, onChange, onError } = props
  const saved = shownAnswer(draft, question)
  const total = typeof saved === 'number' ? saved : null
  const [years, setYears] = useState(() => (total === null ? '' : String(Math.floor(total / 12))))
  const [months, setMonths] = useState(() => (total === null ? '' : String(total % 12)))
  const write = (nextYears: string, nextMonths: string) => {
    setYears(nextYears)
    setMonths(nextMonths)
    const next = Number(nextYears) * 12 + Number(nextMonths)
    const valid = next <= MOST_MONTHS
    onChange(answer(draft, question, (nextYears || nextMonths) && valid ? next : undefined))
    if (!valid) onError('기간을 다시 확인해 주세요.')
  }
  const box = (value: string, unit: string, first: boolean, onType: (digits: string) => void) => <div className={styles.money}>
    <input data-first-input={first || undefined} className={styles.input} inputMode="numeric" autoComplete="off" placeholder="0" maxLength={3} value={value}
      aria-label={unit} aria-describedby={describedBy} aria-invalid={invalid || undefined} onChange={(event) => onType(event.target.value.replace(/\D/g, ''))} />
    <span className={styles.unit}>{unit}</span>
  </div>
  return <div role="group" aria-labelledby={props.titleId}>
    <span className={styles.label}>{FIELD_COPY[question].inputLabel}</span>
    <div className={styles.pair}>
      {box(years, '년', true, (digits) => write(digits, months))}
      {box(months, '개월', false, (digits) => write(years, digits))}
    </div>
  </div>
}

function RegionControl(props: ControlProps) {
  const { question, draft, onChange, onPick } = props
  const groupRef = useRef<HTMLDivElement>(null)
  const province = draft.provinceCode
  const shownProvince = useRef(province)
  useEffect(() => {
    if (shownProvince.current === province) return
    shownProvince.current = province
    // 누른 버튼이 사라지므로 바뀐 목록으로 초점을 옮긴다.
    groupRef.current?.focus({ preventScroll: true })
  }, [province])
  const code = shownAnswer(draft, question)
  const pickDistrict = (base: ConditionDraft, next: string) => onPick({ ...setAnswer(base, 'RESIDENCE_REGION', next), provinceCode: next.slice(0, 2) })
  const pickProvince = (next: string) => {
    const base = { ...setAnswer(draft, 'RESIDENCE_REGION', undefined), provinceCode: next }
    const districts = districtOptions(next)
    // 세종처럼 시·군·구가 하나뿐이면 더 묻지 않는다.
    if (districts.length === 1) pickDistrict(base, districts[0][0])
    else onChange(base)
  }
  const name = province === null ? null : shortProvinceName(province)
  return <div ref={groupRef} tabIndex={-1} role="group" aria-label={name ? `${name} 시·군·구` : '시·도'} aria-describedby={props.describedBy} className={styles.region}>
    {province === null
      ? <Choices layout="grid" options={provinceOptions().map(([value]) => ({ value, label: shortProvinceName(value) }))} selected={typeof code === 'string' ? code.slice(0, 2) : null} aria-labelledby={props.titleId} onSelect={pickProvince} />
      : <>
        <button type="button" className={styles.province} aria-label={`${name}, 시·도 다시 고르기`} onClick={() => onChange({ ...draft, provinceCode: null })}><b>{name}</b><span>시·도 다시 고르기<Icon name="right" size={18} /></span></button>
        <Choices layout="grid" options={districtOptions(province).map(([value, label]) => ({ value, label }))} selected={typeof code === 'string' ? code : null} aria-labelledby={props.titleId}
          onSelect={(next) => pickDistrict(draft, next)} />
      </>}
  </div>
}
