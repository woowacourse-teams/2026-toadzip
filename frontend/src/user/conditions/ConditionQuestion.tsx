import { useEffect, useId, useRef, useState, type ReactNode, type RefObject } from 'react'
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
import { NOT_APPLICABLE, isDateEvent, livesAlone, setAnswer, validateDate, type ConditionDraft, type Question } from './conditionDraft'
import { FAMILY_TYPE_COPY, FIELD_COPY } from './conditionFieldCopy'
import { ageAt, formatAge, formatDigitsAsDate, formatDots, formatWon } from './conditionFormat'
import { questionCopy } from './conditionQuestions'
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
  /** 값이 바뀔 때마다 */
  readonly onChange: (next: ConditionDraft) => void
  /** 하나를 골라 답이 끝났을 때 */
  readonly onPick: (next: ConditionDraft) => void
  readonly onError: (message: string | null) => void
  /** 답 바로 아래에 놓을 버튼 */
  readonly children?: ReactNode
}

export function ConditionQuestion({ question, draft, error, today, titleRef, fresh = false, onChange, onPick, onError, children }: ConditionQuestionProps) {
  const id = useId()
  const copy = questionCopy(question, draft)
  const describedBy = [copy.help && `${id}-help`, error && `${id}-error`].filter(Boolean).join(' ') || undefined
  const props: ControlProps = {
    question, draft, today, titleId: id, describedBy, invalid: Boolean(error),
    onChange: (next) => { onError(null); onChange(next) },
    onPick: (next) => { onError(null); onPick(next) },
    onError,
  }
  return <section data-condition-question={question} data-error={error ? 'true' : undefined} className={fresh ? `${styles.question} ${styles.fresh}` : styles.question}>
    <h3 id={id} ref={titleRef} tabIndex={-1} className={styles.title}>{copy.title}</h3>
    {copy.help && <p id={`${id}-help`} className={styles.help}>{copy.help}</p>}
    <div className={styles.control}><Control {...props} /></div>
    {error && <p id={`${id}-error`} className={styles.error} role="alert">{error}</p>}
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
  readonly onChange: (next: ConditionDraft) => void
  readonly onPick: (next: ConditionDraft) => void
  readonly onError: (message: string | null) => void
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

function Choices<T extends string | number | boolean>({ options, selected, layout, onSelect, ...group }: {
  readonly options: readonly Option<T>[]
  readonly selected: T | null
  readonly layout: 'list' | 'grid' | 'pair'
  readonly onSelect: (value: T) => void
  readonly 'aria-labelledby'?: string
  readonly 'aria-label'?: string
  readonly 'aria-describedby'?: string
}) {
  return <div role="group" {...group} className={styles[layout]}>
    {options.map(({ value, label, description }) => <button key={String(value)} type="button" className={styles.option} aria-pressed={selected === value}
      // 두 번 누른 뒤쪽 클릭은 방금 나타난 다음 질문에 떨어지므로 답으로 받지 않는다.
      onClick={(event) => { if (event.detail < 2) onSelect(value) }}>
      <span>{label}</span>{description && <small>{description}</small>}
    </button>)}
  </div>
}

const groupLabel = ({ titleId, describedBy }: ControlProps) => ({ 'aria-labelledby': titleId, 'aria-describedby': describedBy })

const SITUATIONS: readonly Option<Situation>[] = [
  { value: 'student', label: '대학생이에요', description: '휴학생·졸업 예정자를 인정하는지는 공고마다 달라요' },
  { value: 'seeker', label: '취업을 준비하고 있어요', description: '학교를 졸업·중퇴한 지 2년 이내이고 지금 소득 활동을 하지 않아요' },
  { value: 'none', label: '둘 다 아니에요' },
]

function SituationControl(props: ControlProps) {
  return <Choices layout="list" options={SITUATIONS} selected={situationOf(props.draft)} {...groupLabel(props)}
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
  return <Choices layout="list" options={livesAlone(draft) ? OWNERS_ALONE : OWNERS} selected={ownerOf(draft, question)} {...groupLabel(props)}
    onSelect={(owner) => props.onPick(answerOwner(draft, question, owner))} />
}

function BoolControl(props: ControlProps) {
  const value = shownAnswer(props.draft, props.question)
  return <Choices layout="list" options={[{ value: true, label: '예' }, { value: false, label: '아니요' }]} selected={typeof value === 'boolean' ? value : null} {...groupLabel(props)}
    onSelect={(next) => props.onPick(answer(props.draft, props.question, next))} />
}

const FAMILY_TYPES = (Object.keys(FAMILY_TYPE_COPY) as FamilyType[]).map((value) => ({ value, ...FAMILY_TYPE_COPY[value] }))

function FamilyTypeControl(props: ControlProps) {
  return <Choices layout="list" options={FAMILY_TYPES} selected={(props.draft.answers.FAMILY_TYPE as FamilyType | undefined) ?? null} {...groupLabel(props)}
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
  for (let n = 1; n < most; n += 1) options.push({ value: n, label: !children && n === 1 ? '나 혼자' : `${n}명` })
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

function DateInput({ value, example, onType, label, ...props }: { readonly value: string; readonly example: string | undefined; readonly onType: (text: string) => void; readonly label?: string } & Pick<ControlProps, 'titleId' | 'describedBy' | 'invalid'>) {
  return <input data-first-input className={styles.input} inputMode="numeric" autoComplete="off" placeholder={`예) ${example}`} maxLength={10} value={value}
    aria-label={label} aria-labelledby={label ? undefined : props.titleId} aria-describedby={props.describedBy} aria-invalid={props.invalid || undefined}
    onChange={(event) => onType(formatDigitsAsDate(event.target.value.replace(/\D/g, '').slice(0, 8)))} />
}

function ageReading(birth: string, today: string): string {
  const age = ageAt(birth, today)
  const target = age >= 65 ? '고령자' : age <= 39 ? '청년' : null
  return target ? `${formatAge(birth, today)} · ${target} 공고도 함께 비교해 드려요` : formatAge(birth, today)
}

function DateControl(props: ControlProps) {
  const { question, draft, today, onChange, onError } = props
  const { example, notApplicableLabel } = FIELD_COPY[question]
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
    <DateInput {...props} value={text} example={example} onType={type} />
    {question === 'BIRTH_DATE' && <p className={styles.reading} aria-live="polite">{date && ageReading(date, today)}</p>}
    {notApplicableLabel && <Shortcut pressed={saved === NOT_APPLICABLE} onClick={() => { setText(''); props.onPick(answer(draft, question, NOT_APPLICABLE)) }}>{notApplicableLabel}</Shortcut>}
  </>
}

function Shortcut({ pressed, onClick, children }: { readonly pressed: boolean; readonly onClick: () => void; readonly children: ReactNode }) {
  return <button type="button" className={styles.shortcut} aria-pressed={pressed} onClick={onClick}>{children}</button>
}

const EVENT_DATE_LABEL: Record<DateEventKind, string> = { REGISTERED: '혼인신고일', PLANNED: '혼인신고 예정일', BORN: '막내 생년월일', EXPECTED: '출산 예정일' }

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
    <Choices layout="pair" options={kinds.map(([value, label]) => ({ value, label }))} selected={kind} aria-label="날짜 종류"
      onSelect={(next) => { setPicked(next); write(text, next) }} />
    <DateInput {...props} label={EVENT_DATE_LABEL[kind]} value={text} example={example} onType={(next) => { setText(next); write(next, picked) }} />
  </>
}

/** 연봉으로 적으면 12로 나눠 만원 단위로 맞춘 한 달 금액을 저장한다. */
function toWon(text: string, yearly: boolean): number | undefined {
  if (!text) return undefined
  return (yearly ? Math.round(Number(text) / 12) : Number(text)) * 10_000
}

function MoneyControl(props: ControlProps) {
  const { question, draft, titleId, describedBy, invalid, onChange, onPick } = props
  const { monthly = false, example, zeroLabel } = FIELD_COPY[question]
  const saved = shownAnswer(draft, question)
  const won = typeof saved === 'number' ? saved : null
  const [text, setText] = useState(() => (won ? String(won / 10_000) : ''))
  const [yearly, setYearly] = useState(false)
  const type = (next: string) => {
    const digits = next.replace(/\D/g, '').replace(/^0+(?=\d)/, '').slice(0, 7)
    setText(digits)
    onChange(answer(draft, question, toWon(digits, yearly)))
  }
  const measure = (next: boolean) => {
    setYearly(next)
    if (text) onChange(answer(draft, question, toWon(text, next)))
  }
  return <>
    {monthly && <Choices layout="pair" options={[{ value: false, label: '한 달 금액' }, { value: true, label: '연봉' }]} selected={yearly} aria-label="금액 단위" onSelect={measure} />}
    <div className={styles.money}>
      <input data-first-input className={styles.input} inputMode="numeric" autoComplete="off" placeholder={`예) ${yearly ? Number(example) * 12 : example}`} maxLength={8} value={text}
        aria-labelledby={titleId} aria-describedby={describedBy} aria-invalid={invalid || undefined} onChange={(event) => type(event.target.value)} />
      <span className={styles.unit}>만원</span>
    </div>
    <div className={styles.under}>
      <p className={styles.reading} aria-live="polite">{won ? `${monthly ? '월 ' : ''}${formatWon(won)}` : ''}</p>
      {zeroLabel && <Shortcut pressed={won === 0} onClick={() => { setText(''); onPick(answer(draft, question, 0)) }}>{zeroLabel}</Shortcut>}
    </div>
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
  return <div role="group" aria-labelledby={props.titleId} className={styles.pair}>
    {box(years, '년', true, (digits) => write(digits, months))}
    {box(months, '개월', false, (digits) => write(years, digits))}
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
      ? <Choices layout="grid" options={provinceOptions().map(([value]) => ({ value, label: shortProvinceName(value) }))} selected={null} aria-labelledby={props.titleId} onSelect={pickProvince} />
      : <>
        <button type="button" className={styles.province} aria-label={`${name}, 시·도 다시 고르기`} onClick={() => onChange({ ...draft, provinceCode: null })}><b>{name}</b><span>시·도 다시 고르기</span></button>
        <Choices layout="grid" options={districtOptions(province).map(([value, label]) => ({ value, label }))} selected={typeof code === 'string' ? code : null} aria-labelledby={props.titleId}
          onSelect={(next) => pickDistrict(draft, next)} />
      </>}
  </div>
}
