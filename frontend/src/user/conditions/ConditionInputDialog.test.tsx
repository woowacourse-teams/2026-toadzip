import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { useState } from 'react'
import { describe, expect, it, vi } from 'vitest'
import { askedLabels } from './conditionInput'
import { ConditionInputDialog, type ConditionInputDialogProps } from './ConditionInputDialog'
import { LATER, emptyDraft, setAnswer, toProfile, type ConditionDraft } from './conditionDraft'
import type { Fact, ProfileField } from './conditionsModel'

const TODAY = '2026-11-06'
/** 혼자 사는 미혼이 처음 묻는 질문에 모두 답한 것 */
const filled: ConditionDraft = {
  answers: {
    BIRTH_DATE: '1996-03-02', RESIDENCE_REGION: '11140', IS_UNIVERSITY_STUDENT: false, IS_JOB_SEEKER: false, FAMILY_TYPE: 'UNMARRIED', REGISTERED_FAMILY_COUNT: 1,
    APPLICANT_OWNS_HOUSE: false, FAMILY_OWNS_HOUSE: false, APPLICANT_OWNS_CAR: false, FAMILY_OWNS_CAR: false,
    APPLICANT_MONTHLY_INCOME: 2_300_000, HOUSEHOLD_MONTHLY_INCOME: 2_300_000, APPLICANT_ASSETS: 30_000_000, FAMILY_TOTAL_ASSETS: 30_000_000,
  },
  familyDetails: 'PROVIDED',
  provinceCode: '11',
}

function renderDialog(props: Partial<ConditionInputDialogProps> = {}) {
  const handlers = { onDraftChange: vi.fn(), onSubmit: vi.fn(), onLogin: vi.fn(), onClose: vi.fn() }
  render(<ConditionInputDialog request={{ mode: 'full', step: 1, origin: 'detail' }} initialDraft={emptyDraft()} editing={false} member={false}
    today={TODAY} saving={false} {...handlers} {...props} />)
  return handlers
}

const press = (name: string | RegExp) => fireEvent.click(screen.getByRole('button', { name }))
/** 넘기기 버튼. 다음 질문의 이름이나 할 일이 적혀 있다. */
const NEXT = /^(다음: |입력한 내용 확인하기$|이 답으로 바꾸기$|이 답 넣기$)/
const write = (value: string, next: string | RegExp = NEXT) => { fireEvent.change(screen.getByRole('textbox'), { target: { value } }); press(next) }
const question = (name: string) => screen.getByRole('heading', { level: 3, name })

const known = (value: Fact['value']): Fact => ({ state: 'PROVIDED', value })
const none: Fact = { state: 'NOT_APPLICABLE' }

describe('saved meaning', () => {
  // 옛 3단계 창에서 같은 사람이 모든 칸을 채웠을 때 저장되던 값이다.
  const youth: Partial<Record<ProfileField, Fact>> = {
    BIRTH_DATE: known('1996-03-02'), RESIDENCE_REGION: known('11440'), CURRENT_REGION_RESIDENCE_MONTHS: known(26), CURRENT_LEASE_END_DATE: known('2027-09-30'),
    IS_UNIVERSITY_STUDENT: known(false), IS_JOB_SEEKER: known(false), APPLICANT_OWNS_HOUSE: known(false), APPLICANT_OWNS_CAR: known(false), APPLICANT_CAR_VALUE: none,
    APPLICANT_ASSETS: known(30_000_000), APPLICANT_MONTHLY_INCOME: known(2_300_000), FAMILY_TYPE: known('UNMARRIED'), IS_HOUSEHOLD_SEPARATED: known(true),
    REGISTERED_FAMILY_COUNT: known(1), HOUSEHOLD_MONTHLY_INCOME: known(2_300_000), FAMILY_OWNS_HOUSE: known(false), FAMILY_OWNS_CAR: known(false), FAMILY_CAR_VALUE: none, FAMILY_TOTAL_ASSETS: known(30_000_000),
  }
  const newlywed: Partial<Record<ProfileField, Fact>> = {
    BIRTH_DATE: known('1994-08-11'), RESIDENCE_REGION: known('41130'), CURRENT_REGION_RESIDENCE_MONTHS: known(30), CURRENT_LEASE_END_DATE: known('2027-06-15'),
    IS_UNIVERSITY_STUDENT: known(false), IS_JOB_SEEKER: known(false), APPLICANT_OWNS_HOUSE: known(false), APPLICANT_OWNS_CAR: known(true), APPLICANT_CAR_VALUE: known(18_000_000),
    APPLICANT_ASSETS: known(60_000_000), APPLICANT_MONTHLY_INCOME: known(3_100_000), FAMILY_TYPE: known('COUPLE_OR_ENGAGED'), REGISTERED_FAMILY_COUNT: known(3),
    MARRIAGE_EVENT: known({ kind: 'REGISTERED', date: '2023-04-01' }), HAS_CHILDREN_OR_PREGNANCY: known(true), CHILDREN_COUNT_INCLUDING_FETUS: known(1),
    YOUNGEST_CHILD: known({ kind: 'BORN', date: '2025-03-10' }), IS_DUAL_INCOME: known(true), HOUSEHOLD_MONTHLY_INCOME: known(5_600_000),
    FAMILY_OWNS_HOUSE: known(false), FAMILY_OWNS_CAR: known(true), FAMILY_CAR_VALUE: known(18_000_000), FAMILY_TOTAL_ASSETS: known(140_000_000),
  }
  const senior: Partial<Record<ProfileField, Fact>> = {
    BIRTH_DATE: known('1958-05-20'), RESIDENCE_REGION: known('52210'), CURRENT_REGION_RESIDENCE_MONTHS: known(240), CURRENT_LEASE_END_DATE: none,
    IS_UNIVERSITY_STUDENT: known(false), IS_JOB_SEEKER: known(false), APPLICANT_OWNS_HOUSE: known(false), APPLICANT_OWNS_CAR: known(false), APPLICANT_CAR_VALUE: none,
    APPLICANT_ASSETS: known(40_000_000), APPLICANT_MONTHLY_INCOME: known(600_000), FAMILY_TYPE: known('COUPLE_OR_ENGAGED'), REGISTERED_FAMILY_COUNT: known(2),
    MARRIAGE_EVENT: known({ kind: 'REGISTERED', date: '1985-06-10' }), HAS_CHILDREN_OR_PREGNANCY: known(true), CHILDREN_COUNT_INCLUDING_FETUS: known(2),
    YOUNGEST_CHILD: known({ kind: 'BORN', date: '1990-02-14' }), IS_DUAL_INCOME: known(false), HOUSEHOLD_MONTHLY_INCOME: known(950_000),
    FAMILY_OWNS_HOUSE: known(false), FAMILY_OWNS_CAR: known(false), FAMILY_CAR_VALUE: none, FAMILY_TOTAL_ASSETS: known(70_000_000),
  }

  it.each<[string, Partial<Record<ProfileField, Fact>>, readonly ProfileField[], () => void]>([
    ['an unmarried youth living alone', youth, ['CURRENT_REGION_RESIDENCE_MONTHS', 'CURRENT_LEASE_END_DATE', 'IS_HOUSEHOLD_SEPARATED'], () => {
      write('19960302'); press('서울'); press('마포구'); press('둘 다 아니에요')
      press(/^미혼/); press('나 혼자')
      press('없어요'); press('없어요'); write('230'); write('3000')
    }],
    ['a double-income newlywed couple with a child and a car', newlywed, ['CURRENT_REGION_RESIDENCE_MONTHS', 'CURRENT_LEASE_END_DATE', 'APPLICANT_CAR_VALUE', 'APPLICANT_ASSETS', 'APPLICANT_MONTHLY_INCOME'], () => {
      write('19940811'); press('경기'); press('성남시'); press('둘 다 아니에요')
      press(/^부부·예비부부/); write('20230401'); press('1명'); write('20250310'); press('3명')
      press('아무도 없어요'); press('나에게 있어요'); write('1800'); press('예'); write('560'); write('14000')
    }],
    ['a couple aged 65 or older', senior, ['CURRENT_REGION_RESIDENCE_MONTHS', 'CURRENT_LEASE_END_DATE', 'MARRIAGE_EVENT', 'HAS_CHILDREN_OR_PREGNANCY', 'CHILDREN_COUNT_INCLUDING_FETUS', 'YOUNGEST_CHILD', 'APPLICANT_ASSETS', 'APPLICANT_MONTHLY_INCOME'], () => {
      write('19580520'); press('전북'); press('김제시'); press('둘 다 아니에요')
      press(/^부부·예비부부/); press('2명')
      press('아무도 없어요'); press('아무도 없어요'); press('아니요'); write('95'); write('7000')
    }],
  ])('saves the same facts as before for %s and leaves the unasked ones out', (_, before, unasked, answerAll) => {
    const handlers = renderDialog()
    answerAll()
    press('로그인하고 이 공고와 비교하기')
    const saved = toProfile(handlers.onSubmit.mock.calls[0][0])
    expect(saved.familyDetailsState).toBe('PROVIDED')
    expect(saved.facts).toEqual(Object.fromEntries(Object.entries(before).filter(([field]) => !unasked.includes(field as ProfileField))))
  })
})

describe('ConditionInputDialog full mode', () => {
  it('returns focus to the opening button when leaving from the confirm dialog', async () => {
    function Page() {
      const [open, setOpen] = useState(false)
      return <><button type="button" onClick={() => setOpen(true)}>내 조건과 비교하기</button>
        {open && <ConditionInputDialog request={{ mode: 'full', step: 1, origin: 'detail' }} initialDraft={filled} editing={false} member={false}
          today={TODAY} saving={false} onDraftChange={vi.fn()} onSubmit={vi.fn()} onLogin={vi.fn()} onClose={() => setOpen(false)} />}</>
    }
    render(<Page />)
    const opener = screen.getByRole('button', { name: '내 조건과 비교하기' })
    opener.focus()
    fireEvent.click(opener)
    const close = screen.getByRole('button', { name: '닫기' })
    close.focus()
    fireEvent.click(close)
    fireEvent.click(screen.getByRole('button', { name: '그만두기' }))
    await waitFor(() => expect(opener).toHaveFocus())
  })

  it('stays on the question and focuses the input until it is answered', () => {
    renderDialog()
    press(NEXT)
    expect(screen.getByRole('alert')).toHaveTextContent('날짜를 여덟 자리로 입력해 주세요.')
    expect(screen.getByRole('textbox', { name: /생년월일을 알려 주세요/ })).toHaveFocus()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '20100101' } })
    press(NEXT)
    expect(screen.getByRole('alert')).toHaveTextContent('만 19세 이상부터 이용할 수 있어요.')
  })

  it('says where the button leads and stays grey until the question is answered', () => {
    renderDialog()
    const next = () => screen.getByRole('button', { name: NEXT })
    expect(next()).toHaveTextContent('다음: 거주지역')
    expect(next()).toHaveAttribute('aria-disabled', 'true')
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '19960302' } })
    expect(next()).not.toHaveAttribute('aria-disabled')
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '20100101' } })
    expect(next()).toHaveAttribute('aria-disabled', 'true')
  })

  it('leaves the answer just given in sight of the next question', () => {
    renderDialog({ initialDraft: { ...filled, answers: { ...filled.answers, REGISTERED_FAMILY_COUNT: undefined, FAMILY_OWNS_HOUSE: undefined, APPLICANT_OWNS_HOUSE: undefined } } })
    expect(screen.getByRole('status')).toBeEmptyDOMElement()
    press('3명')
    expect(screen.getByRole('status')).toHaveTextContent('가족 수 3명')
    press('나중에 입력할게요')
    expect(screen.getByRole('status')).toHaveTextContent('주택 나중에 입력')
    press('이전 질문')
    expect(screen.getByRole('status')).toBeEmptyDOMElement()
  })

  it('moves focus to each new question, straight into its input when it is typed', () => {
    renderDialog()
    write('19960302')
    expect(question('지금 어디에 살고 있나요?')).toHaveFocus()
    press('서울'); press('중구'); press('둘 다 아니에요'); press(/^부부·예비부부/)
    expect(screen.getByRole('textbox', { name: /혼인신고일/ })).toHaveFocus()
  })

  it('does not answer the next question with the second half of a double click', () => {
    renderDialog({ initialDraft: { ...filled, answers: { ...filled.answers, REGISTERED_FAMILY_COUNT: undefined, FAMILY_OWNS_HOUSE: undefined, APPLICANT_OWNS_HOUSE: undefined, FAMILY_OWNS_CAR: undefined, APPLICANT_OWNS_CAR: undefined } } })
    press('나 혼자')
    fireEvent.click(screen.getByRole('button', { name: '없어요' }), { detail: 2 })
    expect(question('내 이름으로 된 집이 있나요?')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '없어요' }), { detail: 1 })
    expect(question('내 이름으로 된 자동차가 있나요?')).toBeInTheDocument()
  })

  it('shows how far along the input is as a bar that never goes back, without counting questions', () => {
    renderDialog({ initialDraft: setAnswer({ ...filled, answers: { BIRTH_DATE: '1996-03-02', RESIDENCE_REGION: '11140', IS_UNIVERSITY_STUDENT: false, IS_JOB_SEEKER: false } }, 'FAMILY_TYPE', undefined) })
    const steps = () => within(screen.getByRole('list', { name: '입력 순서' })).getAllByRole('listitem')
    const filled3 = () => steps().reduce((sum, step) => sum + parseFloat(step.querySelector<HTMLElement>('[style]')!.style.width), 0)
    let last = filled3()
    expect(steps()[1]).toHaveAttribute('aria-current', 'step')
    for (const choose of [/^부부·예비부부/, '신고 예정이에요', '2명', '나중에 입력할게요', '3명', '아무도 없어요', '나에게 있어요', '나중에 입력할게요', '예']) {
      press(choose)
      if (choose === '신고 예정이에요') press('나중에 입력할게요')
      expect(filled3()).toBeGreaterThan(last)
      last = filled3()
    }
    expect(steps()[2]).toHaveAttribute('aria-current', 'step')
    expect(screen.queryByText(/남은 질문/)).not.toBeInTheDocument()
  })

  it('skips an amount for later and saves it as unknown', () => {
    const handlers = renderDialog({ initialDraft: setAnswer(setAnswer(filled, 'FAMILY_TOTAL_ASSETS', undefined), 'APPLICANT_ASSETS', undefined) })
    press('나중에 입력할게요')
    press('로그인하고 이 공고와 비교하기')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ FAMILY_TOTAL_ASSETS: { state: 'UNKNOWN' }, APPLICANT_ASSETS: { state: 'UNKNOWN' } })
  })

  it('takes the skip button away once an amount is typed so that a slip does not erase it', () => {
    renderDialog({ initialDraft: setAnswer(setAnswer(filled, 'FAMILY_TOTAL_ASSETS', undefined), 'APPLICANT_ASSETS', undefined) })
    const later = () => screen.queryByRole('button', { name: '나중에 입력할게요' })
    expect(later()).toBeInTheDocument()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '9000' } })
    expect(later()).not.toBeInTheDocument()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '' } })
    expect(later()).toBeInTheDocument()
  })

  it('lets someone who does not know what the family owns move on', () => {
    const handlers = renderDialog({ initialDraft: { ...filled, familyDetails: 'SKIPPED', answers: { ...filled.answers, REGISTERED_FAMILY_COUNT: 3, FAMILY_OWNS_HOUSE: undefined, FAMILY_OWNS_CAR: undefined, FAMILY_TOTAL_ASSETS: undefined } }, member: true })
    expect(question('집을 가진 가족이 있나요?')).toBeInTheDocument()
    press('나중에 입력할게요'); press('나중에 입력할게요'); press(NEXT)
    expect(question('가족의 자산은 모두 얼마인가요?')).toBeInTheDocument()
    write('9000')
    expect(screen.getByText("비워 둔 2개가 필요한 공고는 비교 결과에 '입력 필요'로 나와요.")).toBeInTheDocument()
    press('이 공고와 비교하기')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ APPLICANT_OWNS_HOUSE: known(false), FAMILY_OWNS_HOUSE: { state: 'UNKNOWN' }, FAMILY_OWNS_CAR: { state: 'UNKNOWN' } })
  })

  it('does not offer to skip whether someone living alone owns a house', () => {
    renderDialog({ initialDraft: { ...filled, answers: { ...filled.answers, FAMILY_OWNS_HOUSE: undefined, APPLICANT_OWNS_HOUSE: undefined } } })
    expect(question('내 이름으로 된 집이 있나요?')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 입력할게요' })).not.toBeInTheDocument()
  })

  it('goes back one question at a time with the answers kept', () => {
    renderDialog()
    expect(screen.queryByRole('button', { name: '이전 질문' })).not.toBeInTheDocument()
    write('19960302'); press('서울')
    press('이전 질문')
    expect(screen.getByRole('button', { name: '부산' })).toBeInTheDocument()
    press('이전 질문')
    expect(screen.getByRole('textbox')).toHaveValue('1996.03.02')
    press(NEXT); press('서울'); press('중구')
    press('이전 질문')
    expect(screen.getByRole('button', { name: '중구' })).toHaveAttribute('aria-pressed', 'true')
    press(NEXT)
    expect(question('대학생이거나 취업을 준비하고 있나요?')).toBeInTheDocument()
  })

  it('tells a guest at the first question that the result needs a login', () => {
    const handlers = renderDialog()
    expect(screen.getByText(/비교 결과는 로그인한 뒤에 볼 수 있어요/)).toBeInTheDocument()
    press('먼저 로그인하기')
    expect(handlers.onLogin).toHaveBeenCalledOnce()
    write('19960302')
    expect(screen.queryByRole('button', { name: '먼저 로그인하기' })).not.toBeInTheDocument()
  })

  it('resumes at the first unanswered question and reports the group being answered', () => {
    const handlers = renderDialog({ initialDraft: { ...filled, answers: { ...filled.answers, REGISTERED_FAMILY_COUNT: undefined } }, member: true })
    expect(question('등본에 함께 있는 가족은 몇 명인가요?')).toBeInTheDocument()
    expect(handlers.onDraftChange).toHaveBeenLastCalledWith(expect.anything(), 2)
    press('나 혼자')
    expect(handlers.onDraftChange).toHaveBeenLastCalledWith(expect.anything(), 3)
  })

  it('opens the summary when everything is answered', () => {
    const handlers = renderDialog({ initialDraft: filled, member: true })
    expect(question('입력을 마쳤어요')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '생년월일 1996.03.02 (만 30세) 수정' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '총자산 3,000만 원 수정' })).toBeInTheDocument()
    expect(screen.getByText(/내 계정에 보관돼요/)).toBeInTheDocument()
    expect(handlers.onDraftChange).toHaveBeenLastCalledWith(filled, 4)
  })

  it('fixes one answer from the summary and comes straight back', () => {
    const handlers = renderDialog({ initialDraft: filled, member: true })
    press(/^거주지역/)
    press('종로구')
    expect(screen.getByRole('button', { name: /^거주지역 서울 종로구/ })).toHaveFocus()
    press('이 공고와 비교하기')
    expect(handlers.onSubmit).toHaveBeenCalledWith(expect.objectContaining({ answers: expect.objectContaining({ RESIDENCE_REGION: '11110' }) }))
  })

  it('reads no income as 없음', () => {
    renderDialog({ initialDraft: setAnswer(filled, 'HOUSEHOLD_MONTHLY_INCOME', 0), member: true })
    expect(screen.getByRole('button', { name: '월소득 없음 수정' })).toBeInTheDocument()
  })

  it('asks only the questions a fixed answer brings before coming back', () => {
    renderDialog({ initialDraft: filled, member: true })
    press(/^가족 수/)
    press('2명')
    expect(question('집을 가진 가족이 있나요?')).toBeInTheDocument()
    press('아무도 없어요'); press('아무도 없어요'); write('500', '다음: 가족 총자산'); write('9000', '이 답으로 바꾸기')
    expect(question('입력을 마쳤어요')).toBeInTheDocument()
  })

  it('labels the final button by membership and origin', () => {
    const { unmount } = render(<ConditionInputDialog request={{ mode: 'full', step: 4, origin: 'detail' }} initialDraft={filled} editing={false} member={false}
      today={TODAY} saving={false} onDraftChange={vi.fn()} onSubmit={vi.fn()} onLogin={vi.fn()} onClose={vi.fn()} />)
    expect(screen.getByRole('button', { name: '로그인하고 이 공고와 비교하기' })).toBeInTheDocument()
    expect(screen.getByText('카카오·Google 간편 로그인 후 바로 보여 드려요. 입력한 내용도 함께 저장돼요.')).toBeInTheDocument()
    unmount()
    const handlers = renderDialog({ request: { mode: 'full', step: 4, origin: 'list' }, initialDraft: filled, member: true })
    press('지원 가능한 공고 확인하기')
    expect(handlers.onSubmit).toHaveBeenCalledWith(filled)
  })

  it('says 저장하기 when editing or starting from My Page', () => {
    renderDialog({ request: { mode: 'full', step: 4, origin: 'mypage' }, initialDraft: filled, member: true })
    expect(screen.getByRole('button', { name: '저장하기' })).toBeInTheDocument()
  })

  it('shows autosave only for a member entering a new profile', () => {
    renderDialog({ initialDraft: setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), member: true })
    expect(screen.getByText('자동 저장됨')).toBeInTheDocument()
  })

  it('asks before a guest leaves with typed answers', () => {
    const handlers = renderDialog({ initialDraft: filled })
    press('닫기')
    fireEvent.click(within(screen.getByRole('alertdialog', { name: '입력을 그만둘까요?' })).getByRole('button', { name: '계속 입력하기' }))
    expect(handlers.onClose).not.toHaveBeenCalled()
    press('닫기')
    press('그만두기')
    expect(handlers.onClose).toHaveBeenCalled()
  })

  it('closes only the question when Escape is pressed on it', () => {
    const handlers = renderDialog({ initialDraft: filled })
    fireEvent(screen.getByRole('dialog', { name: '내 조건 입력' }), new Event('cancel', { cancelable: true }))
    fireEvent(screen.getByRole('alertdialog'), new Event('cancel', { cancelable: true }))
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(handlers.onClose).not.toHaveBeenCalled()
  })
})

describe('ConditionInputDialog editing a saved profile', () => {
  const edit = (props: Partial<ConditionInputDialogProps> = {}) => renderDialog({ initialDraft: filled, editing: true, member: true, ...props })

  it('starts from the list of answers, including what only some announcements need', () => {
    edit()
    expect(screen.getByRole('heading', { name: '내 조건 수정' })).toBeInTheDocument()
    const later = screen.getByRole('region', { name: '일부 공고만 보는 조건' })
    expect(within(later).getAllByRole('button').map((button) => button.textContent)).toEqual(['현재 지역 거주기간 입력하기', '현재 집 계약 종료일 입력하기', '세대분리 여부 입력하기'])
  })

  it('opens the family type directly when the comparison asks for it', () => {
    edit({ request: { mode: 'full', step: 3, origin: 'detail' } })
    expect(question('가족 형태를 골라 주세요')).toBeInTheDocument()
    press('입력한 내용으로 돌아가기')
    expect(question('고칠 항목을 골라 주세요')).toBeInTheDocument()
  })

  it('does not drag the user through questions that were already empty', () => {
    edit({ initialDraft: { ...filled, familyDetails: 'SKIPPED' } })
    press(/^거주지역/)
    press('종로구')
    expect(question('고칠 항목을 골라 주세요')).toBeInTheDocument()
  })

  it('asks again how long the user has lived there when the region changes', () => {
    const handlers = edit({ initialDraft: setAnswer(filled, 'CURRENT_REGION_RESIDENCE_MONTHS', 30) })
    press(/^거주지역/)
    press('종로구')
    expect(question('지금 사는 지역에서 얼마나 살았나요?')).toBeInTheDocument()
    fireEvent.change(screen.getByRole('textbox', { name: '년' }), { target: { value: '1' } })
    press('이 답으로 바꾸기')
    press('저장하기')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ RESIDENCE_REGION: known('11110'), CURRENT_REGION_RESIDENCE_MONTHS: known(12) })
  })

  it('asks to save when closing after a change and closes quietly without one', () => {
    const handlers = edit()
    press(/^대학생·취업준비생/)
    press(/^대학생이에요/)
    press('닫기')
    fireEvent.click(within(screen.getByRole('alertdialog', { name: '수정한 내용을 저장할까요?' })).getByRole('button', { name: '저장하기' }))
    expect(handlers.onSubmit).toHaveBeenCalledWith(expect.objectContaining({ answers: expect.objectContaining({ IS_UNIVERSITY_STUDENT: true }) }))
  })

  it('says it adds an answer that was empty and changes one that was not', () => {
    edit({ initialDraft: setAnswer(setAnswer(filled, 'FAMILY_TOTAL_ASSETS', undefined), 'APPLICANT_ASSETS', undefined) })
    press(/^총자산/)
    expect(screen.getByRole('button', { name: '이 답 넣기' })).toBeInTheDocument()
    press('입력한 내용으로 돌아가기')
    press(/^월소득/)
    expect(screen.getByRole('button', { name: '이 답으로 바꾸기' })).toBeInTheDocument()
  })

  it('restores the saved answer when going back before finishing a new one', () => {
    const handlers = edit()
    press(/^생년월일/)
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '1994' } })
    press('입력한 내용으로 돌아가기')
    expect(screen.getByRole('button', { name: /^생년월일 1996.03.02/ })).toHaveFocus()
    press(/^가족 수/)
    press('3명')
    press('입력한 내용으로 돌아가기')
    expect(screen.getByRole('button', { name: '가족 수 1명 수정' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '월소득 월 230만 원 수정' })).toBeInTheDocument()
    press('닫기')
    expect(handlers.onClose).toHaveBeenCalled()
  })

  it('does not save an unfinished answer from the close question', () => {
    const handlers = edit()
    const saveFromClose = () => { press('닫기'); fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '저장하기' })) }
    press(/^생년월일/)
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '20100101' } })
    saveFromClose()
    expect(handlers.onSubmit).not.toHaveBeenCalled()
    expect(screen.getByRole('alert')).toHaveTextContent('만 19세 이상부터 이용할 수 있어요.')
    expect(screen.getByRole('textbox')).toHaveFocus()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '19950302' } })
    saveFromClose()
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts.BIRTH_DATE).toEqual(known('1995-03-02'))
    // 저장하지 못하면 이유와 저장 버튼이 있는 화면에 남는다.
    expect(question('고칠 항목을 골라 주세요')).toBeInTheDocument()
  })

  it('hides the skip button on a question that is already answered until it is cleared', () => {
    edit()
    press(/^총자산/)
    expect(screen.queryByRole('button', { name: '나중에 입력할게요' })).not.toBeInTheDocument()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '' } })
    press('나중에 입력할게요')
    expect(screen.getByRole('button', { name: '총자산 입력하기' })).toHaveFocus()
  })

  it('closes quietly when nothing changed', () => {
    const handlers = edit()
    press(/^거주지역/)
    press('입력한 내용으로 돌아가기')
    press('닫기')
    expect(handlers.onClose).toHaveBeenCalled()
  })
})

describe('ConditionInputDialog partial mode', () => {
  const family: ConditionDraft = setAnswer({ ...filled, answers: { ...filled.answers, APPLICANT_ASSETS: LATER } }, 'REGISTERED_FAMILY_COUNT', 2)

  it('자녀가 있는지 모르는 부부에게 막내 생년월일이 필요하면 자녀부터 묻는다', () => {
    const answers = { ...filled.answers, BIRTH_DATE: '1955-05-20', FAMILY_TYPE: 'COUPLE_OR_ENGAGED', HAS_CHILDREN_OR_PREGNANCY: undefined, CHILDREN_COUNT_INCLUDING_FETUS: undefined, YOUNGEST_CHILD: undefined } as const
    const couple: ConditionDraft = { ...filled, answers }
    expect(askedLabels(['YOUNGEST_CHILD'], couple)).toEqual(['자녀 수'])
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['YOUNGEST_CHILD'], origin: 'detail' }, initialDraft: couple, member: true })
    expect(screen.queryByText('막내의 생년월일을 알려 주세요')).not.toBeInTheDocument()
    press('1명')
    expect(screen.getByText('막내의 생년월일을 알려 주세요')).toBeInTheDocument()
    press('없어요')
    press('저장하고 다시 비교')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts.HAS_CHILDREN_OR_PREGNANCY).toEqual(known(false))
  })

  it('asks only the requested item and requires a value', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'detail' }, initialDraft: family, member: true })
    expect(screen.getByRole('heading', { name: '본인 자산 입력' })).toBeInTheDocument()
    expect(screen.getByText('저장하면 이 공고와 바로 다시 비교해요.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '나중에 입력할게요' })).not.toBeInTheDocument()
    press('저장하고 다시 비교')
    expect(screen.getByRole('alert')).toHaveTextContent('금액을 입력해 주세요.')
    expect(screen.getByRole('textbox', { name: /내 자산은 모두 얼마인가요\?/ })).toHaveFocus()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '3000' } })
    press('저장하고 다시 비교')
    expect(handlers.onSubmit).toHaveBeenCalledWith(expect.objectContaining({ answers: expect.objectContaining({ APPLICANT_ASSETS: 30_000_000 }) }))
  })

  it('has one button besides closing and keeps it grey until something can be saved', () => {
    renderDialog({ request: { mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'detail' }, initialDraft: family, member: true })
    expect(within(screen.getByRole('dialog')).getAllByRole('button').map((button) => button.getAttribute('aria-label') ?? button.textContent)).toEqual(['닫기', '자산이 없어요', '저장하고 다시 비교'])
    const save = screen.getByRole('button', { name: '저장하고 다시 비교' })
    expect(save).toHaveAttribute('aria-disabled', 'true')
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '3000' } })
    expect(save).not.toHaveAttribute('aria-disabled')
  })

  it('saves what is known when several items are asked at once', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_OWNS_HOUSE', 'FAMILY_TOTAL_ASSETS'], origin: 'mypage' },
      initialDraft: { ...family, familyDetails: 'SKIPPED', answers: { ...family.answers, FAMILY_OWNS_HOUSE: undefined, FAMILY_TOTAL_ASSETS: undefined } }, member: true })
    expect(screen.getByRole('heading', { name: '추가 정보 입력' })).toBeInTheDocument()
    expect(screen.getByText(/아는 것만 입력해도 돼요/)).toBeInTheDocument()
    fireEvent.click(within(screen.getByRole('group', { name: '집을 가진 가족이 있나요?' })).getByRole('button', { name: '아무도 없어요' }))
    press('저장하기')
    expect(handlers.onSubmit).toHaveBeenCalledWith(expect.objectContaining({ familyDetails: 'PROVIDED', answers: expect.objectContaining({ APPLICANT_OWNS_HOUSE: false, FAMILY_OWNS_HOUSE: false }) }))
  })

  it('asks the car value together with who owns the car', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_CAR_VALUE'], origin: 'detail' }, initialDraft: { ...family, familyDetails: 'SKIPPED' }, member: true })
    press('저장하고 다시 비교')
    expect(screen.getByRole('alert')).toHaveTextContent('하나를 골라 주세요.')
    press('다른 가족에게만 있어요')
    fireEvent.change(screen.getByRole('textbox', { name: /가장 비싼 자동차는 얼마인가요\?/ }), { target: { value: '1800' } })
    press('저장하고 다시 비교')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ APPLICANT_OWNS_CAR: known(false), FAMILY_OWNS_CAR: known(true), FAMILY_CAR_VALUE: known(18_000_000) })
  })

  it('rejects my car costing more than the most expensive family car', () => {
    const owner = { ...setAnswer(family, 'APPLICANT_OWNS_CAR', true) }
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_CAR_VALUE', 'APPLICANT_CAR_VALUE'], origin: 'detail' }, initialDraft: owner, member: true })
    fireEvent.change(screen.getByRole('textbox', { name: /가장 비싼 자동차는 얼마인가요\?/ }), { target: { value: '1000' } })
    fireEvent.change(screen.getByRole('textbox', { name: /내 자동차는 얼마인가요\?/ }), { target: { value: '2000' } })
    press('저장하고 다시 비교')
    expect(screen.getByRole('alert')).toHaveTextContent('가족의 가장 비싼 자동차(1,000만 원)보다 높을 수 없어요.')
    expect(handlers.onSubmit).not.toHaveBeenCalled()
  })

  it('brings up the household questions again when the family count changes', () => {
    renderDialog({ request: { mode: 'partial', fields: ['REGISTERED_FAMILY_COUNT'], origin: 'mypage' }, initialDraft: filled, member: true })
    expect(screen.getAllByRole('heading', { level: 3 })).toHaveLength(1)
    press('2명')
    expect(screen.getAllByRole('heading', { level: 3 }).map((heading) => heading.textContent)).toEqual([
      '등본에 함께 있는 가족은 몇 명인가요?', '집을 가진 가족이 있나요?', '자동차를 가진 가족이 있나요?', '가족의 한 달 소득은 모두 얼마인가요?', '가족의 자산은 모두 얼마인가요?'])
  })

  it('saves the answer already shown for an applicant living alone', () => {
    const applicantOnly: ConditionDraft = { ...filled, familyDetails: 'SKIPPED', answers: { ...filled.answers, FAMILY_OWNS_HOUSE: undefined, HOUSEHOLD_MONTHLY_INCOME: undefined } }
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_OWNS_HOUSE', 'HOUSEHOLD_MONTHLY_INCOME'], origin: 'detail' }, initialDraft: applicantOnly, member: true })
    expect(screen.getByRole('button', { name: '없어요' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('textbox')).toHaveValue('230')
    press('저장하고 다시 비교')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ FAMILY_OWNS_HOUSE: known(false), HOUSEHOLD_MONTHLY_INCOME: known(2_300_000) })
  })

  it('saves another item after complaining that everything was empty', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_OWNS_HOUSE', 'HOUSEHOLD_MONTHLY_INCOME'], origin: 'detail' },
      initialDraft: { ...family, answers: { ...family.answers, FAMILY_OWNS_HOUSE: undefined, APPLICANT_OWNS_HOUSE: undefined, HOUSEHOLD_MONTHLY_INCOME: undefined } }, member: true })
    press('저장하고 다시 비교')
    expect(screen.getByRole('alert')).toHaveTextContent('아는 항목을 하나 이상 입력해 주세요.')
    expect(handlers.onSubmit).not.toHaveBeenCalled()
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '400' } })
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    press('저장하고 다시 비교')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ HOUSEHOLD_MONTHLY_INCOME: known(4_000_000) })
  })

  it('does not drop a date typed halfway when another item is filled', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['CURRENT_LEASE_END_DATE', 'APPLICANT_ASSETS'], origin: 'mypage' }, initialDraft: family, member: true })
    fireEvent.change(screen.getByRole('textbox', { name: /내 자산은 모두 얼마인가요\?/ }), { target: { value: '3000' } })
    fireEvent.change(screen.getByRole('textbox', { name: /지금 사는 집의 계약은 언제 끝나나요\?/ }), { target: { value: '202705' } })
    press('저장하기')
    expect(screen.getByRole('alert')).toHaveTextContent('날짜를 여덟 자리로 입력해 주세요.')
    expect(screen.getByRole('button', { name: '저장하기' })).toHaveAttribute('aria-disabled', 'true')
    expect(handlers.onSubmit).not.toHaveBeenCalled()
    fireEvent.change(screen.getByRole('textbox', { name: /지금 사는 집의 계약은 언제 끝나나요\?/ }), { target: { value: '20270501' } })
    expect(screen.getByRole('button', { name: '저장하기' })).not.toHaveAttribute('aria-disabled')
  })

  it('keeps a question that a change brought up even when the old answer is typed again', () => {
    renderDialog({ request: { mode: 'partial', fields: ['RESIDENCE_REGION'], origin: 'mypage' }, initialDraft: setAnswer(filled, 'CURRENT_REGION_RESIDENCE_MONTHS', 24), member: true })
    press('종로구')
    fireEvent.change(screen.getByRole('textbox', { name: '년' }), { target: { value: '2' } })
    expect(screen.getByRole('textbox', { name: '년' })).toHaveValue('2')
  })

  it('saves with Enter like the full dialog', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['HOUSEHOLD_MONTHLY_INCOME'], origin: 'mypage' }, initialDraft: filled, member: true })
    const input = screen.getByRole<HTMLInputElement>('textbox')
    fireEvent.change(input, { target: { value: '' } })
    // Enter는 칸이 든 form을 기본 버튼으로 제출한다. jsdom은 이 동작을 흉내 내지 않아 제출을 직접 부른다.
    input.form?.requestSubmit()
    expect(handlers.onSubmit).not.toHaveBeenCalled()
    fireEvent.change(input, { target: { value: '350' } })
    input.form?.requestSubmit()
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts.HOUSEHOLD_MONTHLY_INCOME).toEqual(known(3_500_000))
  })

  it.each<[string, ProfileField, () => void, string]>([
    ['the region is only half chosen', 'RESIDENCE_REGION', () => { press('서울, 시·도 다시 고르기'); press('부산') }, '시·군·구까지 골라 주세요.'],
    ['the birth date is cleared', 'BIRTH_DATE', () => fireEvent.change(screen.getByRole('textbox'), { target: { value: '' } }), '날짜를 여덟 자리로 입력해 주세요.'],
  ])('does not erase a saved answer when %s', (_, field, clear, message) => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: [field], origin: 'mypage' }, initialDraft: filled, member: true })
    clear()
    press('저장하기')
    expect(screen.getByRole('alert')).toHaveTextContent(message)
    expect(handlers.onSubmit).not.toHaveBeenCalled()
  })

  it('makes the user answer or skip what a changed answer brings up', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['REGISTERED_FAMILY_COUNT'], origin: 'mypage' }, initialDraft: filled, member: true })
    screen.getByRole('button', { name: '3명' }).focus()
    press('3명')
    expect(screen.getByRole('button', { name: '3명' })).toHaveFocus()
    expect(screen.getByRole('status')).toHaveTextContent('바꾼 답에 따라 아래 질문도 함께 답해 주세요.')
    press('저장하기')
    expect(handlers.onSubmit).not.toHaveBeenCalled()
    expect(screen.getAllByRole('alert')).toHaveLength(4)
    for (const button of screen.getAllByRole('button', { name: '나중에 입력할게요' })) fireEvent.click(button)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    press('저장하기')
    expect(toProfile(handlers.onSubmit.mock.calls[0][0]).facts).toMatchObject({ REGISTERED_FAMILY_COUNT: known(3), HOUSEHOLD_MONTHLY_INCOME: { state: 'UNKNOWN' }, APPLICANT_MONTHLY_INCOME: known(2_300_000) })
  })

  it('clears an amount typed for the couple when the applicant is no longer a couple', () => {
    const withParents = setAnswer({ ...filled, familyDetails: 'PROVIDED' }, 'REGISTERED_FAMILY_COUNT', 3)
    renderDialog({ request: { mode: 'partial', fields: ['FAMILY_TYPE'], origin: 'mypage' }, initialDraft: withParents, member: true })
    press(/^부부·예비부부/)
    const income = () => screen.getByRole('textbox', { name: /가족 한 달 소득/ })
    fireEvent.change(income(), { target: { value: '700' } })
    press(/^미혼/)
    expect(income()).toHaveValue('')
  })

  it('asks the family count with a changed family type even if it was empty before', () => {
    const recounted: ConditionDraft = { ...setAnswer(filled, 'FAMILY_TYPE', 'COUPLE_OR_ENGAGED'), answers: { ...filled.answers, FAMILY_TYPE: 'COUPLE_OR_ENGAGED', REGISTERED_FAMILY_COUNT: undefined } }
    renderDialog({ initialDraft: recounted, editing: true, member: true })
    press(/^가족 형태/)
    press(/^미혼/)
    expect(question('등본에 함께 있는 가족은 몇 명인가요?')).toBeInTheDocument()
  })

  it('counts a mistyped amount as something to lose but not one typed and cleared', () => {
    const skipped: ConditionDraft = { ...family, familyDetails: 'SKIPPED', answers: { ...family.answers, FAMILY_TOTAL_ASSETS: undefined } }
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['FAMILY_TOTAL_ASSETS'], origin: 'mypage' }, initialDraft: skipped, member: true })
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '90000000' } })
    press('닫기')
    press('저장하지 않고 닫기')
    expect(handlers.onClose).toHaveBeenCalledTimes(1)
    fireEvent.click(within(screen.getByRole('alertdialog')).getByRole('button', { name: '저장하기' }))
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '' } })
    press('닫기')
    expect(handlers.onClose).toHaveBeenCalledTimes(2)
  })

  it('asks before closing only when something changed', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'detail' }, initialDraft: family, member: true })
    fireEvent.change(screen.getByRole('textbox'), { target: { value: '3000' } })
    press('닫기')
    expect(handlers.onClose).not.toHaveBeenCalled()
    fireEvent.click(within(screen.getByRole('alertdialog', { name: '수정한 내용을 저장할까요?' })).getByRole('button', { name: '저장하기' }))
    expect(handlers.onSubmit).toHaveBeenCalledWith(expect.objectContaining({ answers: expect.objectContaining({ APPLICANT_ASSETS: 30_000_000 }) }))
  })

  it('cancels without confirmation when nothing changed', () => {
    const handlers = renderDialog({ request: { mode: 'partial', fields: ['APPLICANT_ASSETS'], origin: 'detail' }, initialDraft: family, member: true })
    press('닫기')
    expect(handlers.onClose).toHaveBeenCalled()
  })
})
