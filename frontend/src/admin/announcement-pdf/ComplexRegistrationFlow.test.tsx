import { useState } from 'react'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { ComplexDecisions } from './ComplexDecision'
import { scenario, savedSheet } from './fixtures/workspace'
import type { JsonWorkspace } from '../announcement-json/api'
import type { ComplexResolution, ComplexResolutions } from '../supply/supplyCorrectionApi'
import { assembledSheet, assembleReview, createReview, rebaseReview, withResolutions, type Review } from './review'

const api = vi.hoisted(() => ({ requestManagementApi: vi.fn(), getManagementDetail: vi.fn(), getManagementPage: vi.fn() }))
vi.mock('../management/api', async original => ({ ...await original<typeof import('../management/api')>(), ...api }))
const registration = vi.hoisted(() => ({ createHousingComplex: vi.fn() }))
vi.mock('../registration/api', async original => ({ ...await original<typeof import('../registration/api')>(), ...registration }))
const lookup = vi.hoisted(() => ({ lookupAddresses: vi.fn() }))
vi.mock('./addressLookupApi', () => lookup)

beforeEach(() => vi.resetAllMocks())

it('같은 이름의 단지가 없어 새 단지를 등록하면 PDF 단지의 주택형 모두를 그 단지에 연결하고, 주택타입은 저장할 때 새로 만들게 한다', async () => {
  const { review: original, workspace } = scenario('hansville')
  const name = original.extraction.sheet.housingTypes[0].complexName!
  const extraction = { ...original.extraction, complexes: [{ name, address: '서울특별시 중구 세종대로 110', totalHouseholdCount: null, parkingCount: null }] }
  let latest = createReview(extraction, workspace, {})
  api.getManagementDetail.mockResolvedValue({ ...workspace.detail, data: { ...workspace.detail.data, address: { pnu: '1114010100100010000' } } })
  api.getManagementPage.mockResolvedValue({ items: [] })
  api.requestManagementApi.mockImplementation(async (_path: string, method: string) => { if (method === 'GET') return []; throw new Error('주택타입을 화면에서 만들지 않습니다.') })
  lookup.lookupAddresses.mockResolvedValue([{ roadAddress: '서울특별시 중구 세종대로 110', jibunAddress: '', pnu: '1114010100100010000', legalDongCode: '1114010100', provinceCode: '11', cityCountyDistrictCode: '11140', latitude: 37.5, longitude: 127, matchesKeyword: true }])
  registration.createHousingComplex.mockResolvedValue({ housingComplexId: 99, name })
  function Test() {
    const [review, setReview] = useState(latest)
    return <ComplexDecisions review={review} workspace={workspace} onChange={next => { latest = next; setReview(next) }} />
  }
  render(<Test />)
  // 같은 이름의 단지가 없으면 새 단지 등록으로 전환한다.
  expect(await screen.findByRole('group', { name: '주택형 1 새 단지 등록' })).toBeVisible()
  expect(screen.queryByRole('button', { name: '단지 검색' })).not.toBeInTheDocument()
  await waitFor(() => expect(screen.getByRole('button', { name: '단지 등록하고 연결' })).toBeEnabled())
  fireEvent.click(screen.getByRole('button', { name: '단지 등록하고 연결' }))
  await waitFor(() => expect(latest.complexes[name]).toMatchObject({ housingComplexId: 99, supplyPnu: '1114010100100010000', category: 'NEW_SUPPLY', chosen: true }))
  expect(registration.createHousingComplex).toHaveBeenCalledTimes(1)
  expect(within(screen.getByRole('group', { name: `PDF 단지 ${name}` })).getByText('직접 선택')).toBeVisible()
  const sheet = assembledSheet(latest, workspace)
  expect(sheet.housingTypes.map(type => [type.name, type.housingComplexId, type.housingTypeId, type.newHousingType?.name])).toEqual([['26A', 99, null, '26A'], ['26B', 99, null, '26B']])
})

it('같은 이름의 단지가 검색되면 등록을 대신 열지 않고, 결과가 없으면 등록으로 전환하고 검색을 오가도 입력을 유지한다', async () => {
  const { review, workspace } = scenario('hansville')
  api.getManagementPage.mockResolvedValueOnce({ items: [{ id: 5, name: '같은 이름 단지', subtitle: '서울특별시 중구 세종대로 1', provider: 'LH', rental: null }] })
  const first = render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  expect(await screen.findByText('같은 이름 단지')).toBeVisible()
  expect(screen.queryByRole('group', { name: '주택형 1 새 단지 등록' })).not.toBeInTheDocument()
  expect(screen.getByRole('button', { name: '새 단지 등록' })).toBeVisible()
  first.unmount()

  api.getManagementPage.mockResolvedValue({ items: [] })
  render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  await screen.findByRole('group', { name: '주택형 1 새 단지 등록' })
  fireEvent.change(screen.getByLabelText('단지명'), { target: { value: '직접 입력한 단지' } })
  fireEvent.click(screen.getByRole('button', { name: '기존 단지 검색' }))
  expect(screen.getByRole('button', { name: '단지 검색' })).toBeVisible()
  expect(screen.queryByRole('group', { name: '주택형 1 새 단지 등록' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '새 단지 등록' }))
  expect(screen.getByLabelText('단지명')).toHaveValue('직접 입력한 단지')
  expect(screen.queryByRole('button', { name: '단지 검색' })).not.toBeInTheDocument()
})

/** 서버 단지 찾기 결과 하나를 받은 한스빌 검토. 공고문 개요 주소로 찾았고, 기관 준비 단지가 같은 주소로 짝지어졌다. */
function resolved(result: Partial<ComplexResolution>) {
  const { review: original, workspace } = scenario('hansville')
  const name = original.extraction.sheet.housingTypes[0].complexName!
  const address = '서울특별시 중구 세종대로 110'
  const extraction = { ...original.extraction, complexes: [{ name, address, totalHouseholdCount: 300, parkingCount: null }] }
  const resolutions: ComplexResolutions = { missingFromSheet: [], complexes: [{ sheetName: name, name, address, totalHouseholdCount: 300,
    agencyComplex: { id: 3, name: '한스빌 공고 단지명', roadAddress: address, housingComplexId: 41, housingComplexName: '세종 옛 이름' },
    outcome: 'LINKED', housingComplexId: 41, housingComplexName: '세종 옛 이름', candidates: [{ housingComplexId: 41, name: '세종 옛 이름', roadAddress: address, supplyType: null, totalHouseholdCount: null, renamable: true }], reason: null, ...result }] }
  return { name, address, workspace, review: createReview(extraction, workspace, { 41: [] }, resolutions) }
}
function renderDecisions(initial: Review, workspace: JsonWorkspace) {
  const state = { latest: initial }
  function Test() {
    const [review, setReview] = useState(initial)
    return <ComplexDecisions review={review} workspace={workspace} onChange={next => { state.latest = next; setReview(next) }} />
  }
  render(<Test />)
  return state
}

it('새 단지 등록부터 주택타입 조회가 끝날 때까지 취소·검색 전환·중복 등록을 막는다', async () => {
  const { name, address, workspace, review } = resolved({})
  api.getManagementPage.mockResolvedValue({ items: [] })
  lookup.lookupAddresses.mockResolvedValue([{ roadAddress: address, jibunAddress: '', pnu: '1114010100100010000', legalDongCode: '1114010100', provinceCode: '11', cityCountyDistrictCode: '11140', latitude: 37.5, longitude: 127, matchesKeyword: true }])
  let created!: (value: { housingComplexId: number; name: string }) => void
  let loaded!: (value: []) => void
  registration.createHousingComplex.mockReturnValue(new Promise(resolve => { created = resolve }))
  api.getManagementDetail.mockResolvedValue({ data: {} })
  api.requestManagementApi.mockReturnValue(new Promise(resolve => { loaded = resolve }))
  const state = renderDecisions(review, workspace)
  const button = (name: string) => screen.getByRole('button', { name })
  fireEvent.click(button('변경'))
  fireEvent.click(button('새 단지 등록'))
  await waitFor(() => expect(button('단지 등록하고 연결')).toBeEnabled())
  fireEvent.click(button('단지 등록하고 연결'))
  expect(button('취소')).toBeDisabled()
  expect(button('기존 단지 검색')).toBeDisabled()
  expect(button('등록하는 중…')).toBeDisabled()
  created({ housingComplexId: 99, name: '새 단지' })
  await waitFor(() => expect(api.requestManagementApi).toHaveBeenCalled())
  expect(button('취소')).toBeDisabled()
  expect(button('기존 단지 검색')).toBeDisabled()
  expect(button('단지 등록하고 연결')).toBeDisabled()
  loaded([])
  await waitFor(() => expect(state.latest.complexes[name].housingComplexId).toBe(99))
  expect(button('변경')).toBeEnabled()
  expect(registration.createHousingComplex).toHaveBeenCalledOnce()
})

it('단지 찾기가 공고문 주소로 정한 단지는 고르지 않아도 연결돼 있고, 기관 단지명으로 이름을 바꿀 수 있음을 알리며, 저장에 공고문 단지 값을 보낸다', async () => {
  const { name, address, workspace, review } = resolved({})
  api.getManagementPage.mockResolvedValue({ items: [] })
  expect(review.complexes[name]).toMatchObject({ housingComplexId: 41, housingComplexName: '세종 옛 이름', auto: true, supplyPnu: null, category: null })
  const state = renderDecisions(review, workspace)
  const group = await screen.findByRole('group', { name: `PDF 단지 ${name}` })
  expect(within(group).getByText('세종 옛 이름')).toBeVisible()
  expect(within(group).getByText("적용하면 '세종 옛 이름'의 이름이 공고 단지명 '한스빌 공고 단지명'(으)로 바뀔 수 있습니다. 실제로 바뀌는지는 적용 전 확인 창에서 알려 드립니다.")).toBeVisible()
  // 단지 찾기가 정했으니 서버에 같은 주소를 다시 묻지 않고, 검색·등록은 '변경'를 눌러야 보인다.
  expect(api.requestManagementApi).not.toHaveBeenCalled()
  expect(within(group).queryByRole('button', { name: '단지 검색' })).not.toBeInTheDocument()
  fireEvent.click(within(group).getByRole('button', { name: '변경' }))
  expect(await within(group).findByRole('button', { name: '단지 검색' })).toBeVisible()
  fireEvent.click(within(group).getByRole('button', { name: '취소' }))
  expect(within(group).queryByRole('button', { name: '단지 검색' })).not.toBeInTheDocument()
  const input = assembleReview(state.latest, workspace, { reason: '공고문 대조', sourceUrl: 'https://example.com/notice', sourcePage: null })
  expect(input.correction.sheet.housingTypes.map(type => [type.complexName, type.housingComplexId, type.announcementComplexId])).toEqual([[name, 41, null], [name, 41, null]])
  expect(input.correction.sheet.complexes).toEqual([{ name, roadAddress: address, totalHouseholdCount: 300 }])
})

it('관리자가 고친 단지이거나 기관 준비 단지가 이어진 단지가 아니면 이름을 바꾼다고 알리지 않는다', async () => {
  api.getManagementPage.mockResolvedValue({ items: [] })
  const fixed = resolved({ candidates: [{ housingComplexId: 41, name: '세종 옛 이름', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: false }] })
  const first = render(<ComplexDecisions review={fixed.review} workspace={fixed.workspace} onChange={vi.fn()} />)
  expect(await screen.findByText(/^세종 옛 이름$/)).toBeVisible()
  expect(screen.queryByText(/공고 단지명 .*바뀔 수 있습니다/)).not.toBeInTheDocument()
  first.unmount()
  const other = resolved({ agencyComplex: { id: 3, name: '한스빌 공고 단지명', roadAddress: null, housingComplexId: 77, housingComplexName: '다른 단지' } })
  render(<ComplexDecisions review={other.review} workspace={other.workspace} onChange={vi.fn()} />)
  expect(await screen.findByText(/^세종 옛 이름$/)).toBeVisible()
  expect(screen.queryByText(/공고 단지명 .*바뀔 수 있습니다/)).not.toBeInTheDocument()
})

it('고를 후보가 있으면 대신 고르지 않고 사유와 유형·세대수를 붙인 후보를 먼저 보이며 이름 검색은 공고 유형으로 찾고 결과가 없어도 등록을 열지 않는다', async () => {
  const { name, workspace, review } = resolved({ outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: '같은 주소의 단지가 여럿입니다.',
    candidates: [{ housingComplexId: 41, name: '세종 1동', roadAddress: null, supplyType: 'HAPPY_HOUSING', totalHouseholdCount: 58, renamable: true }, { housingComplexId: 42, name: '세종 2동', roadAddress: '세종대로 1', supplyType: 'HAPPY_HOUSING', totalHouseholdCount: 1092, renamable: true }] })
  const onChange = vi.fn()
  api.getManagementPage.mockResolvedValue({ items: [] })
  expect(review.complexes[name]).toMatchObject({ housingComplexId: null })
  render(<ComplexDecisions review={review} workspace={workspace} rentalType="HAPPY_HOUSING" onChange={onChange} />)
  const group = await screen.findByRole('group', { name: `PDF 단지 ${name}` })
  expect(within(group).getByText(/^같은 주소의 단지가 여럿입니다\./)).toBeVisible()
  const nearby = within(group).getByRole('group', { name: '단지 찾기 후보' })
  expect(within(nearby).getByText('세종 1동 · 행복주택 · 58세대')).toBeVisible()
  expect(within(nearby).getByText('세종 2동 · 세종대로 1 · 행복주택 · 1,092세대')).toBeVisible()
  expect(within(nearby).getAllByRole('button').map(button => button.textContent)).toEqual(['세종 1동에 연결', '세종 2동에 연결'])
  expect((api.getManagementPage.mock.calls.at(-1)![1] as URLSearchParams).get('rental')).toBe('HAPPY_HOUSING')
  expect(await within(group).findByRole('button', { name: '단지 검색' })).toBeEnabled()
  expect(within(group).queryByText('일치하는 단지가 없습니다.')).not.toBeInTheDocument()
  expect(within(group).queryByRole('group', { name: '주택형 1 새 단지 등록' })).not.toBeInTheDocument()
  expect(within(group).getByRole('button', { name: '새 단지 등록' })).toBeVisible()
  fireEvent.click(within(nearby).getByRole('button', { name: '세종 1동에 연결' }))
  expect(group).toHaveTextContent('같은 주소인지 확인하세요')
  expect(onChange).not.toHaveBeenCalled()
  fireEvent.click(within(group).getByRole('button', { name: '다시 선택' }))
  expect(within(group).getByRole('group', { name: '단지 찾기 후보' })).toBeVisible()
})

it('주소가 없어 후보 없이 고르게 한 단지는 등록부터 열지 않고 이름 검색으로 찾은 기존 단지를 보인다', async () => {
  const { name, workspace, review } = resolved({ outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, candidates: [], agencyComplex: null, address: null,
    reason: '공고문과 기관 자료에 단지 주소가 없어 주소로 찾지 못했습니다. 이름으로 찾으세요.' })
  api.getManagementPage.mockResolvedValue({ items: [{ id: 5, name: '같은 이름 단지', subtitle: '서울특별시 중구 세종대로 1', provider: 'LH', rental: 'HAPPY_HOUSING',
    complex: { totalHouseholdCount: 92 } }] })
  render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  const group = await screen.findByRole('group', { name: `PDF 단지 ${name}` })
  expect(within(group).getByText(/^공고문과 기관 자료에 단지 주소가 없어/)).toBeVisible()
  expect(await within(group).findByText('같은 이름 단지')).toBeVisible()
  expect(within(group).getByText('서울특별시 중구 세종대로 1 · 행복주택 · 92세대')).toBeVisible()
  expect(within(group).queryByRole('group', { name: '주택형 1 새 단지 등록' })).not.toBeInTheDocument()
  expect(within(group).queryByRole('group', { name: '단지 찾기 후보' })).not.toBeInTheDocument()
})

it('등록된 단지가 없다고 나오면 이름 검색 결과가 있어도 공고문 개요 값으로 새 단지 등록을 바로 연다', async () => {
  const { name, workspace, review } = resolved({ outcome: 'NEW', housingComplexId: null, housingComplexName: null, candidates: [], agencyComplex: null, reason: '공고문 주소의 단지가 등록돼 있지 않습니다.' })
  api.getManagementPage.mockResolvedValue({ items: [{ id: 5, name: '같은 이름 단지', subtitle: '서울특별시 중구 세종대로 1', provider: 'LH', rental: null }] })
  lookup.lookupAddresses.mockResolvedValue([])
  render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  const group = await screen.findByRole('group', { name: `PDF 단지 ${name}` })
  const registration = within(group).getByRole('group', { name: '주택형 1 새 단지 등록' })
  expect(within(registration).getByDisplayValue(name)).toBeVisible()
  expect(within(registration).getByLabelText('전체 세대수')).toHaveValue(300)
  expect(within(group).queryByRole('button', { name: '단지 검색' })).not.toBeInTheDocument()
  fireEvent.click(within(group).getByRole('button', { name: '기존 단지 검색' }))
  expect(await within(group).findByText('같은 이름 단지')).toBeVisible()
})

it('공급유형이 바뀌어 다시 받은 단지 찾기 결과로 자동 연결 단지만 다시 정하고, 관리자가 고른 단지는 그대로 둔다', () => {
  const { name, workspace, review } = resolved({})
  const choose: ComplexResolutions = { missingFromSheet: [], complexes: [{ ...review.resolutions!.complexes[0], outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null }] }
  const released = withResolutions(review, workspace, choose, {})
  expect(released.complexes[name]).toMatchObject({ housingComplexId: null })
  expect(released.complexes[name].auto).toBeFalsy()
  expect(released.resolutions).toBe(choose)
  const picked = { ...review, complexes: { [name]: { ...review.complexes[name], housingComplexId: 7, housingComplexName: '고른 단지', chosen: true, auto: false } } }
  expect(withResolutions(picked, workspace, choose, {}).complexes[name]).toMatchObject({ housingComplexId: 7, chosen: true })
  // 단지는 같고 주택타입 후보만 뒤늦게 받으면 후보만 넣는다.
  const types = [{ id: 501, name: '26A', exclusiveArea: 26, supplyArea: null, householdCount: null }]
  expect(withResolutions(review, workspace, review.resolutions!, { 41: types }).rows[0].candidates).toEqual(types)
})

it('기존 연결 변경을 취소하거나 조회에 실패하면 원본을 유지하고, 재시도하면 모든 주택형이 새 단지에만 연결된다', async () => {
  const { review, workspace } = scenario('hansville', undefined, extraction => {
    const sheet = savedSheet(extraction, { id: 3055, name: '익산한스빌' })
    sheet.housingTypes.forEach((type, index) => { type.housingTypeId = 100 + index; type.announcementComplexId = 81 })
    return sheet
  })
  api.getManagementPage.mockResolvedValue({ items: [{ id: 700, name: '새 연결 단지', subtitle: '주소' }] })
  api.getManagementDetail.mockRejectedValueOnce(new Error('단지 조회 실패')).mockResolvedValue({ data: { address: { pnu: '1114010100100010000' } } })
  api.requestManagementApi.mockResolvedValue([])
  const state = renderDecisions(review, workspace)
  const click = async (name: string | RegExp) => fireEvent.click(await screen.findByRole('button', { name }))
  await click('변경')
  await click(/선택.*새 연결 단지/)
  expect(screen.getByText(/26A · 26B/)).toBeVisible()
  await click('취소')
  expect(state.latest).toBe(review)
  await click('변경')
  await click(/선택.*새 연결 단지/)
  await click('저장')
  expect(await screen.findByText('단지 조회 실패')).toBeVisible()
  expect(state.latest).toBe(review)
  await click('저장')
  await screen.findByText('직접 선택')
  for (const current of [state.latest, rebaseReview(state.latest, workspace, { 700: [] })]) {
    const sheet = assembledSheet(current, workspace)
    expect(sheet.housingTypes.map(type => [type.announcementComplexId, type.housingComplexId, type.housingTypeId, type.newHousingType?.name]))
      .toEqual([[81, 700, null, '26A'], [81, 700, null, '26B']])
  }
})

it('공고문에 주소가 없으면 이름이 같은 후보를 한 번에 골라 잇고, 이름이 다른 후보는 남긴다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const complexes = names.map((name, index): ComplexResolution => ({
    sheetName: name, name, address: null, totalHouseholdCount: null, agencyComplex: null, outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: null,
    candidates: [{ housingComplexId: index + 1, name: index === 2 ? '기관 자료의 다른 단지' : name.replace('첨단', '첨단 '), roadAddress: '공고로 ' + index, supplyType: 'PUBLIC_RENTAL_50Y', totalHouseholdCount: 10, renamable: true }],
  }))
  api.getManagementPage.mockResolvedValue({ items: [] })
  api.getManagementDetail.mockResolvedValue({ data: {} })
  api.requestManagementApi.mockResolvedValue([])
  const state = renderDecisions(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace)
  fireEvent.click(screen.getByText('이름이 일치하는 단지 2곳 일괄 연결'))
  fireEvent.click(screen.getByText('후보가 하나인 2곳 모두 고르기'))
  fireEvent.click(screen.getByText('선택한 2곳 연결'))
  await waitFor(() => expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([1, 2, null]))
})

it('재개발임대 공고의 단지는 공급유형으로 거르지 않고 찾는다', async () => {
  const { workspace, review } = resolved({ outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, candidates: [], agencyComplex: null, address: null, reason: null })
  api.getManagementPage.mockResolvedValue({ items: [] })
  lookup.lookupAddresses.mockResolvedValue([])
  render(<ComplexDecisions review={review} workspace={workspace} rentalType="REDEVELOPMENT_RENTAL" onChange={vi.fn()} />)
  await waitFor(() => expect(api.getManagementPage).toHaveBeenCalled())
  // 재개발임대로 등록한 단지도 나오게 유형으로 거르지 않는다.
  expect(api.getManagementPage.mock.calls[0][1].has('rental')).toBe(false)
})

it('도로명 주소가 같은 단일 후보만 한 번에 잇고 주소가 다른 단지는 남긴다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const complexes = names.map((name, index): ComplexResolution => ({
    sheetName: name, name, address: '공고로 ' + index, totalHouseholdCount: null, agencyComplex: null,
    outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: null,
    candidates: [{ housingComplexId: index + 1, name, roadAddress: index === 2 ? '다른 주소' : '공고로 ' + index,
      supplyType: null, totalHouseholdCount: null, renamable: true }],
  }))
  api.getManagementPage.mockResolvedValue({ items: [] })
  api.getManagementDetail.mockResolvedValue({ data: {} })
  api.requestManagementApi.mockResolvedValue([])
  const state = renderDecisions(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace)
  fireEvent.click(screen.getByText('주소가 일치하는 단지 2곳 일괄 연결'))
  expect(screen.getByText('선택한 0곳 연결')).toBeDisabled()
  fireEvent.change(screen.getByLabelText(/공고로 0/), { target: { value: '1' } })
  fireEvent.change(screen.getByLabelText(/공고로 1/), { target: { value: '2' } })
  fireEvent.click(screen.getByText('선택한 2곳 연결'))
  await waitFor(() => expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([1, 2, null]))
})
