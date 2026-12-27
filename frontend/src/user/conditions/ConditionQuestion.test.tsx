import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ConditionQuestion } from './ConditionQuestion'
import { answer } from './conditionAnswers'
import { NOT_APPLICABLE, emptyDraft, setAnswer, type ConditionDraft, type Question } from './conditionDraft'

let latest: ConditionDraft = emptyDraft()
const picked = vi.fn()

function Harness({ question, initial = emptyDraft() }: { question: Question; initial?: ConditionDraft }) {
  const [draft, setDraft] = useState(initial)
  const [error, setError] = useState<string | null>(null)
  latest = draft
  return <ConditionQuestion question={question} draft={draft} error={error} today="2026-11-06" onChange={setDraft}
    onPick={(next) => { picked(); setDraft(next) }} onError={setError} />
}

const alone = answer(answer(emptyDraft(), 'FAMILY_TYPE', 'UNMARRIED'), 'REGISTERED_FAMILY_COUNT', 1)
const couple = answer(emptyDraft(), 'FAMILY_TYPE', 'COUPLE_OR_ENGAGED')
const type = (input: HTMLElement, value: string) => fireEvent.change(input, { target: { value } })
const press = (name: string | RegExp) => fireEvent.click(screen.getByRole('button', { name }))

describe('ConditionQuestion', () => {
  afterEach(() => { vi.useRealTimers() })

  it('converts 만원 input to won and reads it back', () => {
    render(<Harness question="APPLICANT_ASSETS" />)
    type(screen.getByRole('textbox', { name: /내 자산은 모두 얼마인가요\?/ }), '25400')
    expect(latest.answers.APPLICANT_ASSETS).toBe(254_000_000)
    expect(screen.getByText('2억 5,400만 원')).toBeInTheDocument()
  })

  it('takes a yearly salary as a monthly income', () => {
    render(<Harness question="HOUSEHOLD_MONTHLY_INCOME" initial={alone} />)
    press('연봉')
    type(screen.getByRole('textbox', { name: /한 달 소득은 얼마인가요\?/ }), '3200')
    expect(latest.answers).toMatchObject({ HOUSEHOLD_MONTHLY_INCOME: 2_670_000, APPLICANT_MONTHLY_INCOME: 2_670_000 })
    expect(screen.getByText('월 267만 원')).toBeInTheDocument()
    press('한 달 금액')
    expect(latest.answers.HOUSEHOLD_MONTHLY_INCOME).toBe(32_000_000)
  })

  it('refuses an amount typed in won instead of 만원 and says what to type', () => {
    render(<Harness question="HOUSEHOLD_MONTHLY_INCOME" initial={couple} />)
    const input = screen.getByRole('textbox')
    type(input, '5600000')
    fireEvent.blur(input)
    expect(input).toHaveValue('5600000')
    expect(latest.answers.HOUSEHOLD_MONTHLY_INCOME).toBeUndefined()
    expect(screen.getByRole('alert')).toHaveTextContent('5,600,000원이면 560이라고 적어 주세요.')
    type(input, '560')
    expect(latest.answers.HOUSEHOLD_MONTHLY_INCOME).toBe(5_600_000)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('waits until the typing stops before calling an amount wrong', () => {
    vi.useFakeTimers()
    render(<Harness question="HOUSEHOLD_MONTHLY_INCOME" initial={couple} />)
    const input = screen.getByRole('textbox')
    type(input, '560000')
    act(() => { vi.advanceTimersByTime(500) })
    type(input, '5600000')
    act(() => { vi.advanceTimersByTime(500) })
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(input).not.toHaveAttribute('aria-invalid')
    act(() => { vi.advanceTimersByTime(300) })
    expect(screen.getByRole('alert')).toHaveTextContent('5,600,000원이면 560이라고 적어 주세요.')
    expect(input).toHaveAccessibleDescription(/560이라고 적어 주세요/)
  })

  it('names the field above it by whose money it is and how it is counted', () => {
    const { unmount } = render(<Harness question="HOUSEHOLD_MONTHLY_INCOME" initial={couple} />)
    expect(screen.getByText('가족 한 달 소득 합계')).toBeVisible()
    press('연봉')
    expect(screen.getByRole('textbox', { name: /가족 연봉 합계$/ })).toBeInTheDocument()
    unmount()
    render(<Harness question="HOUSEHOLD_MONTHLY_INCOME" initial={alone} />)
    expect(screen.getByText('내 한 달 소득')).toBeVisible()
  })

  it('finishes with zero when there is no income', () => {
    picked.mockClear()
    render(<Harness question="APPLICANT_MONTHLY_INCOME" />)
    press('소득이 없어요')
    expect(latest.answers.APPLICANT_MONTHLY_INCOME).toBe(0)
    expect(picked).toHaveBeenCalledOnce()
  })

  it('formats digits as a date and tells what the age opens', () => {
    render(<Harness question="BIRTH_DATE" />)
    const input = screen.getByRole('textbox', { name: /생년월일을 알려 주세요/ })
    type(input, '19960302')
    expect(input).toHaveValue('1996.03.02')
    expect(latest.answers.BIRTH_DATE).toBe('1996-03-02')
    expect(screen.getByText('만 30세 · 청년 공고도 함께 비교해 드려요')).toBeInTheDocument()
    type(input, '19580520')
    expect(screen.getByText('만 68세 · 고령자 공고도 함께 비교해 드려요')).toBeInTheDocument()
  })

  it('keeps the cursor where a digit in the middle of a date was fixed', () => {
    render(<Harness question="BIRTH_DATE" initial={setAnswer(emptyDraft(), 'BIRTH_DATE', '1994-08-11')} />)
    const input = screen.getByRole<HTMLInputElement>('textbox')
    const edit = (value: string, cursor: number) => fireEvent.change(input, { target: { value, selectionStart: cursor, selectionEnd: cursor } })
    edit('199.08.11', 3)
    expect(input.selectionStart).toBe(3)
    edit(`${input.value.slice(0, 3)}6${input.value.slice(3)}`, 4)
    expect(input).toHaveValue('1996.08.11')
    expect(input.selectionStart).toBe(4)
    // 점 바로 뒤에서 지우면 앞 숫자가 지워진다.
    edit('199608.11', 4)
    expect(input).toHaveValue('1990.81.1')
    expect(input.selectionStart).toBe(3)
  })

  it('ties an invalid date error to the input and keeps no value', () => {
    render(<Harness question="BIRTH_DATE" />)
    const input = screen.getByRole('textbox', { name: /생년월일을 알려 주세요/ })
    type(input, '20100101')
    expect(latest.answers.BIRTH_DATE).toBeUndefined()
    expect(screen.getByRole('alert')).toHaveTextContent('만 19세 이상부터 이용할 수 있어요.')
    expect(input).toHaveAccessibleDescription(/만 19세 이상부터/)
    type(input, '1996')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('tells that a date is unfinished only after its field is left', () => {
    render(<Harness question="BIRTH_DATE" />)
    const input = screen.getByRole('textbox')
    fireEvent.blur(input)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    type(input, '960302')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    fireEvent.blur(input)
    expect(screen.getByRole('alert')).toHaveTextContent('날짜를 여덟 자리로 입력해 주세요.')
    type(input, '19960302')
    fireEvent.blur(input)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('reads a marriage or birth date back so that a wrong year stands out', () => {
    const { unmount } = render(<Harness question="MARRIAGE_EVENT" initial={couple} />)
    type(screen.getByRole('textbox'), '20250401')
    expect(screen.getByText('혼인 2년 차')).toBeInTheDocument()
    type(screen.getByRole('textbox'), '20270301')
    expect(screen.queryByText(/년 차/)).not.toBeInTheDocument()
    unmount()
    render(<Harness question="YOUNGEST_CHILD" initial={answer(couple, 'CHILDREN_COUNT_INCLUDING_FETUS', 1)} />)
    type(screen.getByRole('textbox'), '20250310')
    expect(screen.getByText('만 1세')).toBeInTheDocument()
  })

  it('reopens a saved date and a home without a lease end', () => {
    const { unmount } = render(<Harness question="CURRENT_LEASE_END_DATE" initial={setAnswer(emptyDraft(), 'CURRENT_LEASE_END_DATE', '2027-05-01')} />)
    expect(screen.getByRole('textbox')).toHaveValue('2027.05.01')
    unmount()
    render(<Harness question="CURRENT_LEASE_END_DATE" initial={setAnswer(emptyDraft(), 'CURRENT_LEASE_END_DATE', NOT_APPLICABLE)} />)
    expect(screen.getByRole('textbox')).toHaveValue('')
    expect(screen.getByRole('button', { name: '계약 종료일이 없어요' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('reads a future marriage date as planned until the kind is chosen', () => {
    render(<Harness question="MARRIAGE_EVENT" initial={couple} />)
    type(screen.getByRole('textbox', { name: /혼인신고일/ }), '20250401')
    expect(latest.answers.MARRIAGE_EVENT).toEqual({ kind: 'REGISTERED', date: '2025-04-01' })
    type(screen.getByRole('textbox', { name: /혼인신고일/ }), '20270301')
    expect(latest.answers.MARRIAGE_EVENT).toEqual({ kind: 'PLANNED', date: '2027-03-01' })
    expect(screen.getByRole('textbox', { name: /혼인신고 예정일/ })).toHaveValue('2027.03.01')
    press('신고했어요')
    expect(latest.answers.MARRIAGE_EVENT).toBeUndefined()
    expect(screen.getByRole('alert')).toHaveTextContent('미래 날짜는 입력할 수 없어요.')
  })

  it('stores a stay in years and months as months', () => {
    render(<Harness question="CURRENT_REGION_RESIDENCE_MONTHS" />)
    type(screen.getByRole('textbox', { name: '년' }), '2')
    expect(latest.answers.CURRENT_REGION_RESIDENCE_MONTHS).toBe(24)
    type(screen.getByRole('textbox', { name: /개월/ }), '2')
    expect(latest.answers.CURRENT_REGION_RESIDENCE_MONTHS).toBe(26)
    type(screen.getByRole('textbox', { name: '년' }), '151')
    expect(latest.answers.CURRENT_REGION_RESIDENCE_MONTHS).toBeUndefined()
    expect(screen.getByRole('alert')).toBeInTheDocument()
  })

  it('picks a province and then a district, and lets the province change', () => {
    picked.mockClear()
    render(<Harness question="RESIDENCE_REGION" />)
    press('서울')
    expect(latest.provinceCode).toBe('11')
    expect(screen.getByRole('group', { name: '서울 시·군·구' })).toHaveFocus()
    expect(picked).not.toHaveBeenCalled()
    press('중구')
    expect(latest.answers.RESIDENCE_REGION).toBe('11140')
    press('서울, 시·도 다시 고르기')
    press('경기')
    expect(latest.answers.RESIDENCE_REGION).toBeUndefined()
    expect(screen.getByRole('button', { name: '수원시' })).toBeInTheDocument()
  })

  it('finishes at once for a province with a single district', () => {
    picked.mockClear()
    render(<Harness question="RESIDENCE_REGION" />)
    press('세종')
    expect(latest.answers.RESIDENCE_REGION).toMatch(/^36\d{3}$/)
    expect(picked).toHaveBeenCalledOnce()
  })

  it('counts large families one by one', () => {
    picked.mockClear()
    render(<Harness question="REGISTERED_FAMILY_COUNT" initial={couple} />)
    press('6명 이상')
    expect(picked).not.toHaveBeenCalled()
    press('한 명 늘리기')
    expect(latest.answers.REGISTERED_FAMILY_COUNT).toBe(7)
    press('3명')
    expect(latest.answers.REGISTERED_FAMILY_COUNT).toBe(3)
    expect(picked).toHaveBeenCalledOnce()
  })

  it('asks a couple to count the spouse even on another register', () => {
    const { unmount } = render(<Harness question="REGISTERED_FAMILY_COUNT" initial={couple} />)
    expect(screen.getByText(/배우자와 등본이 다르면 배우자와 그 등본에 있는 자녀도 넣고/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나 혼자' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '1명' })).not.toBeInTheDocument()
    press('2명')
    expect(latest.answers.REGISTERED_FAMILY_COUNT).toBe(2)
    unmount()
    render(<Harness question="REGISTERED_FAMILY_COUNT" />)
    press('나 혼자')
    expect(latest.answers.REGISTERED_FAMILY_COUNT).toBe(1)
  })

  it('lets only a couple answer that there are no children', () => {
    const { unmount } = render(<Harness question="CHILDREN_COUNT_INCLUDING_FETUS" initial={couple} />)
    press('없어요')
    expect(latest.answers.HAS_CHILDREN_OR_PREGNANCY).toBe(false)
    unmount()
    render(<Harness question="CHILDREN_COUNT_INCLUDING_FETUS" initial={answer(emptyDraft(), 'FAMILY_TYPE', 'SINGLE_PARENT')} />)
    expect(screen.queryByRole('button', { name: '없어요' })).not.toBeInTheDocument()
  })

  it('asks a person living alone about themselves and others about the family', () => {
    const { unmount } = render(<Harness question="FAMILY_OWNS_HOUSE" initial={alone} />)
    expect(within(screen.getByRole('group', { name: '내 이름으로 된 집이 있나요?' })).getAllByRole('button').map((button) => button.textContent)).toEqual(['없어요', '있어요'])
    unmount()
    render(<Harness question="FAMILY_OWNS_HOUSE" initial={couple} />)
    press('다른 가족에게만 있어요')
    expect(latest.answers).toMatchObject({ APPLICANT_OWNS_HOUSE: false, FAMILY_OWNS_HOUSE: true })
  })
})
