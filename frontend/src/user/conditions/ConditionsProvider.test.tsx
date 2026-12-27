import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { BookmarkContext, type BookmarkContextValue } from '../bookmarks/BookmarkContext'
import { ConditionsProvider } from './ConditionsProvider'
import { useConditions } from './ConditionsContext'
import { LATER, emptyDraft, setAnswer, toProfile } from './conditionDraft'
import { saveLoginHandoff, saveMemberDraft } from './conditionStorage'
import {
  ConditionsConflictError,
  ConditionsSessionError,
  EMPTY_PROFILE,
  PROFILE_FIELDS,
  type ConditionProfile,
  type ConditionsRepository,
  type StoredConditionProfile,
} from './conditionsModel'

vi.mock('../auth/LoginModal', () => ({ LoginModal: ({ onClose }: { onClose: () => void }) => <div role="dialog" aria-label="로그인"><button type="button" onClick={onClose}>로그인 닫기</button></div> }))

afterEach(() => { sessionStorage.clear(); localStorage.clear(); vi.useRealTimers() })

const savedProfile = toProfile(setAnswer(setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), 'APPLICANT_ASSETS', LATER))

function fakeRepository(initial: StoredConditionProfile = { version: 0, savedAt: null, profile: EMPTY_PROFILE }) {
  let stored: StoredConditionProfile = { reevaluationState: 'DONE', ...initial }
  const repository = {
    loadProfile: vi.fn(async () => stored),
    saveProfile: vi.fn(async ({ expectedVersion, profile }: { expectedVersion: number; profile: ConditionProfile }) => {
      if (expectedVersion !== stored.version) throw new ConditionsConflictError()
      stored = { version: stored.version + 1, savedAt: '2026-11-06T03:00:00.000Z', profile, reevaluationState: 'PENDING' }
      return stored
    }),
    loadComparison: vi.fn(),
    loadListResults: vi.fn(async () => new Map()),
    loadProcessing: vi.fn(async () => ({ profileVersion: stored.version, requestedVersion: stored.version, state: stored.reevaluationState ?? 'DONE' as const, failedAttempts: 0 })),
    loadDiscoveries: vi.fn(async () => ({ items: [], nextCursor: 0, hasMore: false })),
    acknowledgeDiscovery: vi.fn(async () => {}),
    replace(next: StoredConditionProfile) { stored = next },
  }
  return repository
}

function session(mode: BookmarkContextValue['mode'], id = 7): BookmarkContextValue {
  return { mode, user: mode === 'member' ? { id, email: null } : null, listStatus: 'ready', items: [], optimistic: new Map(), pending: new Set(), error: '', reload: vi.fn(), toggle: vi.fn() }
}

function Probe() {
  const conditions = useConditions()
  return <>
    <p>mode:{conditions.mode}</p>
    <p>profile:{String(conditions.hasProfile)}</p>
    <p>revision:{conditions.revision}</p>
    <p>draft:{conditions.memberDraft ? `${conditions.memberDraft.step}` : 'none'}</p>
    <button type="button" onClick={() => conditions.openInput({ mode: 'full', step: 4, origin: 'detail' }, { announcementId: '1' })}>완료 화면 열기</button>
    <button type="button" onClick={() => conditions.openInput({ mode: 'full', step: 1, origin: 'detail' }, { resume: true })}>입력 열기</button>
    <button type="button" onClick={() => conditions.openInput({ mode: 'partial', fields: ['FAMILY_TOTAL_ASSETS'], origin: 'mypage' })}>자산만 열기</button>
    <button type="button" onClick={() => conditions.openNudge('list')}>목록 유도 열기</button>
    <button type="button" onClick={() => conditions.openNudge('detail', { announcementId: '1' })}>상세 유도 열기</button>
  </>
}

function renderProvider(repository: ConditionsRepository, mode: BookmarkContextValue['mode'] = 'member') {
  const factory = vi.fn(() => repository)
  const view = render(<MemoryRouter><BookmarkContext value={session(mode)}>
    <ConditionsProvider createRepository={factory}><Probe /></ConditionsProvider>
  </BookmarkContext></MemoryRouter>)
  return { ...view, factory }
}

describe('ConditionsProvider', () => {
  it('loads the profile once for a member and exposes hasProfile', async () => {
    const repository = fakeRepository({ version: 3, savedAt: '2026-11-05T00:00:00.000Z', profile: savedProfile })
    renderProvider(repository)
    expect(await screen.findByText('mode:member')).toBeInTheDocument()
    expect(screen.getByText('profile:true')).toBeInTheDocument()
    expect(repository.loadProfile).toHaveBeenCalledTimes(1)
  })

  it('stays guest without loading a profile', async () => {
    const repository = fakeRepository()
    renderProvider(repository, 'guest')
    expect(await screen.findByText('mode:guest')).toBeInTheDocument()
    expect(repository.loadProfile).not.toHaveBeenCalled()
  })

  it('saves with the loaded version and bumps the revision', async () => {
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '이 공고와 비교하기' }))
    expect(await screen.findByText('revision:1')).toBeInTheDocument()
    expect(repository.saveProfile).toHaveBeenCalledWith(expect.objectContaining({ expectedVersion: 0 }))
    expect(screen.getByRole('status')).toHaveTextContent('내 조건을 저장했어요 · 현재 정보로 다시 확인하고 있어요')
    expect(screen.queryByRole('heading', { name: '입력을 마쳤어요' })).not.toBeInTheDocument()
  })

  it('keeps the draft and shows the error inside the dialog when saving fails', async () => {
    const repository = fakeRepository()
    repository.saveProfile.mockRejectedValueOnce(new Error('offline'))
    renderProvider(repository)
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '이 공고와 비교하기' }))
    const dialog = screen.getByRole('heading', { name: '입력을 마쳤어요' }).closest('dialog')!
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('저장하지 못했어요. 잠시 후 다시 시도해 주세요.')
    expect(screen.getByText('revision:0')).toBeInTheDocument()
  })

  it('hands the draft over to a new login when the session has ended', async () => {
    const repository = fakeRepository()
    repository.saveProfile.mockRejectedValueOnce(new ConditionsSessionError())
    renderProvider(repository)
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '이 공고와 비교하기' }))
    expect(await screen.findByRole('dialog', { name: '로그인' })).toBeInTheDocument()
    expect(sessionStorage.getItem('toadzip:condition-handoff')).not.toBeNull()
    expect(screen.getByRole('heading', { name: '입력을 마쳤어요' })).toBeInTheDocument()
  })

  it('keeps the member state while the session is being rechecked', async () => {
    const repository = fakeRepository({ version: 3, savedAt: null, profile: savedProfile })
    const factory = vi.fn(() => repository)
    const tree = (mode: BookmarkContextValue['mode']) => <MemoryRouter><BookmarkContext value={session(mode)}>
      <ConditionsProvider createRepository={factory}><Probe /></ConditionsProvider></BookmarkContext></MemoryRouter>
    const { rerender } = render(tree('member'))
    expect(await screen.findByText('profile:true')).toBeInTheDocument()
    rerender(tree('loading'))
    expect(screen.getByText('mode:member')).toBeInTheDocument()
    expect(screen.getByText('profile:true')).toBeInTheDocument()
    rerender(tree('member'))
    await screen.findByText('profile:true')
    expect(repository.loadProfile).toHaveBeenCalledTimes(1)
    rerender(tree('guest'))
    expect(await screen.findByText('mode:guest')).toBeInTheDocument()
  })

  it('hides the previous account profile and open editor while another account loads', async () => {
    const first = fakeRepository({ version: 3, savedAt: null, profile: savedProfile })
    const second = fakeRepository()
    let resolve: (value: StoredConditionProfile) => void = () => {}
    second.loadProfile.mockImplementation(() => new Promise((done) => { resolve = done }))
    const factory = (id: string | null) => id === '7' ? first : second
    const tree = (id: number) => <MemoryRouter><BookmarkContext value={session('member', id)}>
      <ConditionsProvider createRepository={factory}><Probe /></ConditionsProvider></BookmarkContext></MemoryRouter>
    const { rerender } = render(tree(7))
    await screen.findByText('profile:true')
    fireEvent.click(screen.getByRole('button', { name: '입력 열기' }))
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    rerender(tree(8))
    expect(screen.getByText('profile:false')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    await act(async () => resolve({ version: 0, savedAt: null, profile: EMPTY_PROFILE, reevaluationState: 'DONE' }))
    await screen.findByText('mode:member')
    expect(second.saveProfile).not.toHaveBeenCalled()
  })

  it('asks before a login handoff replaces saved conditions', async () => {
    saveLoginHandoff({ draft: setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), origin: 'detail', announcementId: '1' })
    const repository = fakeRepository({ version: 3, savedAt: null, profile: savedProfile })
    renderProvider(repository)
    const confirm = await screen.findByRole('alertdialog', { name: '이미 저장한 내 조건이 있어요' })
    expect(repository.saveProfile).not.toHaveBeenCalled()
    fireEvent.click(within(confirm).getByRole('button', { name: '방금 입력한 내용으로 바꾸기' }))
    expect(await screen.findByText('revision:1')).toBeInTheDocument()
    expect(repository.saveProfile).toHaveBeenCalledWith(expect.objectContaining({ expectedVersion: 3 }))
  })

  it('asks before overwriting a newer profile', async () => {
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('mode:member')
    // 첫 처리 상태 조회가 옛 버전을 읽은 뒤에 서버 데이터를 바꿔야 저장 전에 revision이 오르지 않는다.
    await waitFor(() => expect(repository.loadProcessing).toHaveBeenCalledTimes(1))
    repository.replace({ version: 2, savedAt: '2026-11-06T01:00:00.000Z', profile: savedProfile, reevaluationState: 'DONE' })
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '이 공고와 비교하기' }))
    const confirm = await screen.findByRole('alertdialog', { name: '이미 저장한 내 조건이 있어요' })
    // 충돌로 받은 최신 프로필의 처리 상태 확인이 끝난 뒤에 덮어써야 revision이 저장 한 번만큼만 오른다.
    await waitFor(() => expect(repository.loadProcessing).toHaveBeenCalledTimes(2))
    expect(screen.getByText('revision:0')).toBeInTheDocument()
    fireEvent.click(within(confirm).getByRole('button', { name: '방금 입력한 내용으로 바꾸기' }))
    expect(await screen.findByText('revision:1')).toBeInTheDocument()
    expect(repository.saveProfile).toHaveBeenLastCalledWith(expect.objectContaining({ expectedVersion: 2 }))
  })

  it('hands a guest draft over a real login and saves it after login', async () => {
    saveLoginHandoff({ draft: setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), origin: 'list', announcementId: null })
    const repository = fakeRepository({ version: 0, savedAt: null, profile: {
      familyDetailsState: 'NOT_STARTED', facts: Object.fromEntries(PROFILE_FIELDS.map((field) => [field, { state: 'UNKNOWN' as const }])),
    } })
    renderProvider(repository)
    expect(await screen.findByText('revision:1')).toBeInTheDocument()
    expect(screen.queryByRole('alertdialog')).not.toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('로그인하고 내 조건을 저장했어요 · 현재 정보로 다시 확인하고 있어요')
    expect(sessionStorage.getItem('toadzip:condition-handoff')).toBeNull()
  })

  it('ignores an expired or malformed login handoff', async () => {
    sessionStorage.setItem('toadzip:condition-handoff', '{"draft":1,"origin":"detail","expiresAt":1}')
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('mode:member')
    expect(repository.saveProfile).not.toHaveBeenCalled()
    expect(screen.getByText('revision:0')).toBeInTheDocument()
  })

  it('opens the login for a guest and keeps the done screen when it closes', async () => {
    const repository = fakeRepository()
    renderProvider(repository, 'guest')
    await screen.findByText('mode:guest')
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '로그인하고 이 공고와 비교하기' }))
    expect(screen.getByRole('dialog', { name: '로그인' })).toBeInTheDocument()
    expect(sessionStorage.getItem('toadzip:condition-handoff')).not.toBeNull()
    fireEvent.click(screen.getByRole('button', { name: '로그인 닫기' }))
    expect(screen.getByRole('heading', { name: '입력을 마쳤어요' })).toBeInTheDocument()
    expect(sessionStorage.getItem('toadzip:condition-handoff')).toBeNull()
  })

  it('opens the login from the first question without handing anything over', async () => {
    renderProvider(fakeRepository(), 'guest')
    await screen.findByText('mode:guest')
    fireEvent.click(screen.getByRole('button', { name: '입력 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '먼저 로그인하기' }))
    expect(screen.getByRole('dialog', { name: '로그인' })).toBeInTheDocument()
    expect(sessionStorage.getItem('toadzip:condition-handoff')).toBeNull()
  })

  it('auto-saves a member first draft and resumes it next time', async () => {
    saveMemberDraft('7', { draft: setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), step: 2 })
    renderProvider(fakeRepository())
    expect(await screen.findByText('draft:2')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '입력 열기' }))
    expect(screen.getByRole('heading', { name: '지금 어디에 살고 있나요?' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '서울' }))
    fireEvent.click(screen.getByRole('button', { name: '중구' }))
    expect(screen.getByText('draft:1')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: '닫기' }))
    expect(screen.getByRole('status')).toHaveTextContent('작성하던 내용은 이 기기에 저장해 뒀어요')
    expect(JSON.parse(localStorage.getItem('toadzip:condition-draft:7') ?? '{}').draft.answers.RESIDENCE_REGION).toBe('11140')
  })

  // 3단계 입력 창이 남긴 임시 저장이다. 본인 소득·자산을 먼저 묻고, 가족 정보는 통째로 건너뛸 수 있었다.
  const oldDraft = {
    answers: {
      BIRTH_DATE: '1996-03-02', RESIDENCE_REGION: '11140', CURRENT_REGION_RESIDENCE_MONTHS: 26, CURRENT_LEASE_END_DATE: 'NOT_APPLICABLE',
      IS_UNIVERSITY_STUDENT: false, IS_JOB_SEEKER: false, APPLICANT_OWNS_HOUSE: false, APPLICANT_OWNS_CAR: true, APPLICANT_CAR_VALUE: 9_000_000,
      APPLICANT_ASSETS: 'LATER', APPLICANT_MONTHLY_INCOME: 2_300_000, FAMILY_TYPE: 'UNMARRIED', IS_HOUSEHOLD_SEPARATED: false,
      REGISTERED_FAMILY_COUNT: 3, HOUSEHOLD_MONTHLY_INCOME: 5_000_000,
    },
    familyDetails: 'SKIPPED',
    provinceCode: '11',
  }

  it('resumes a draft saved by the previous three-step dialog without losing an answer', async () => {
    localStorage.setItem('toadzip:condition-draft:7', JSON.stringify({ draft: oldDraft, step: 4, maxStep: 4, savedAt: Date.now() }))
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('draft:4')
    fireEvent.click(screen.getByRole('button', { name: '입력 열기' }))
    // 건너뛴 가족의 집부터 묻는다. 모르면 넘기고, 적어 둔 답은 그대로 둔다.
    fireEvent.click(screen.getByRole('button', { name: '나중에 입력할게요' }))
    expect(screen.getByRole('button', { name: '나에게 있어요' })).toHaveAttribute('aria-pressed', 'true')
    for (const name of ['다음: 가족 차량 최고 가격', '나중에 입력할게요', '다음: 가족 총자산', '나중에 입력할게요', '이 공고와 비교하기']) fireEvent.click(screen.getByRole('button', { name }))
    await screen.findByText('revision:1')
    const { facts } = repository.saveProfile.mock.calls[0][0].profile
    expect(facts).toMatchObject({
      CURRENT_REGION_RESIDENCE_MONTHS: { value: 26 }, CURRENT_LEASE_END_DATE: { state: 'NOT_APPLICABLE' }, IS_HOUSEHOLD_SEPARATED: { value: false },
      APPLICANT_OWNS_HOUSE: { value: false }, FAMILY_OWNS_HOUSE: { state: 'UNKNOWN' }, APPLICANT_CAR_VALUE: { value: 9_000_000 }, FAMILY_OWNS_CAR: { value: true }, FAMILY_CAR_VALUE: { state: 'UNKNOWN' },
      APPLICANT_ASSETS: { state: 'UNKNOWN' }, APPLICANT_MONTHLY_INCOME: { value: 2_300_000 }, HOUSEHOLD_MONTHLY_INCOME: { value: 5_000_000 },
    })
  })

  it('saves a login handoff written by the previous dialog as it was', async () => {
    sessionStorage.setItem('toadzip:condition-handoff', JSON.stringify({ draft: oldDraft, origin: 'detail', announcementId: '1', expiresAt: Date.now() + 60_000 }))
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('revision:1')
    const { familyDetailsState, facts } = repository.saveProfile.mock.calls[0][0].profile
    expect(familyDetailsState).toBe('SKIPPED')
    expect(facts).toMatchObject({ APPLICANT_CAR_VALUE: { value: 9_000_000 }, HOUSEHOLD_MONTHLY_INCOME: { value: 5_000_000 }, CURRENT_REGION_RESIDENCE_MONTHS: { value: 26 } })
    expect(facts.FAMILY_OWNS_CAR?.value).toBeUndefined()
  })

  it('names the saved item the way the dialog named it', async () => {
    const alone = toProfile({ ...emptyDraft(), answers: { FAMILY_TYPE: 'UNMARRIED', REGISTERED_FAMILY_COUNT: 1 } })
    renderProvider(fakeRepository({ version: 1, savedAt: null, profile: alone }))
    await screen.findByText('profile:true')
    fireEvent.click(screen.getByRole('button', { name: '자산만 열기' }))
    fireEvent.change(screen.getByRole('textbox', { name: /자산은 모두 얼마인가요\?/ }), { target: { value: '3000' } })
    fireEvent.click(screen.getByRole('button', { name: '저장하기' }))
    expect(await screen.findByText(/^총자산을 저장했어요/)).toBeInTheDocument()
  })

  it('clears the member draft on logout', async () => {
    saveMemberDraft('7', { draft: setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02'), step: 2 })
    renderProvider(fakeRepository())
    await screen.findByText('draft:2')
    act(() => window.dispatchEvent(new Event('toadzip:logout')))
    expect(localStorage.getItem('toadzip:condition-draft:7')).toBeNull()
    expect(screen.getByText('draft:none')).toBeInTheDocument()
  })

  it('starts the full input from the list nudge', async () => {
    renderProvider(fakeRepository())
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '목록 유도 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '지금 입력해 보기' }))
    expect(screen.queryByRole('heading', { name: /모아 볼 수 있어요/ })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: '생년월일을 알려 주세요' })).toBeInTheDocument()
    expect(sessionStorage.getItem('toadzip:condition-nudge-shown')).toBe('true')
  })

  it('closes an open nudge once conditions are saved', async () => {
    const repository = fakeRepository()
    renderProvider(repository)
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '상세 유도 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '완료 화면 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '이 공고와 비교하기' }))
    expect(await screen.findByText('revision:1')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '지금 입력해 보기' })).not.toBeInTheDocument()
  })

  it('snoozes the detail nudge for later', async () => {
    renderProvider(fakeRepository())
    await screen.findByText('mode:member')
    fireEvent.click(screen.getByRole('button', { name: '상세 유도 열기' }))
    fireEvent.click(screen.getByRole('button', { name: '다음에 할게요' }))
    expect(screen.getByRole('status')).toHaveTextContent('마이페이지 > 내 조건 관리에서도 입력할 수 있어요')
    expect(localStorage.getItem('toadzip:condition-nudge-snooze-until')).not.toBeNull()
  })

})
