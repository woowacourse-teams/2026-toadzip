import { useState } from 'react'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { ComplexDecisions } from './ComplexDecision'
import { applyComplexLink } from './complexLookup'
import { extractionOf, scenario, savedSheet, sheetResponse } from './fixtures/workspace'
import type { JsonWorkspace } from '../announcement-json/api'
import type { ComplexResolution, ComplexResolutions } from '../supply/supplyCorrectionApi'
import { assembledSheet, assembleReview, createReview, rebaseReview, removedType, withResolutions, type Review } from './review'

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
    outcome: 'LINKED', housingComplexId: 41, housingComplexName: '세종 옛 이름', candidates: [{ housingComplexId: 41, name: '세종 옛 이름', roadAddress: address, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }], reason: null, ...result }] }
  return { name, address, workspace, review: createReview(extraction, workspace, { 41: [] }, resolutions) }
}
function renderDecisions(initial: Review, workspace: JsonWorkspace, onRegistering?: (registering: boolean) => void) {
  const state = { latest: initial }
  function Test() {
    const [review, setReview] = useState(initial)
    return <ComplexDecisions review={review} workspace={workspace} onRegistering={onRegistering} onChange={next => { state.latest = next; setReview(next) }} />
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
  const fixed = resolved({ candidates: [{ housingComplexId: 41, name: '세종 옛 이름', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: false, sameName: false }] })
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
    candidates: [{ housingComplexId: 41, name: '세종 1동', roadAddress: null, supplyType: 'HAPPY_HOUSING', totalHouseholdCount: 58, renamable: true, sameName: false }, { housingComplexId: 42, name: '세종 2동', roadAddress: '세종대로 1', supplyType: 'HAPPY_HOUSING', totalHouseholdCount: 1092, renamable: true, sameName: false }] })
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

it('도로명 주소가 같은 후보는 골라서 한 번에 잇고 주소가 다른 단지는 남긴다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const complexes = names.map((name, index): ComplexResolution => ({
    sheetName: name, name, address: '공고로 ' + index, totalHouseholdCount: null, agencyComplex: null,
    outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: null,
    candidates: [{ housingComplexId: index + 1, name, roadAddress: index === 2 ? '다른 주소' : '공고로 ' + index,
      supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }],
  }))
  api.getManagementPage.mockResolvedValue({ items: [] })
  api.getManagementDetail.mockResolvedValue({ data: {} })
  api.requestManagementApi.mockResolvedValue([])
  const state = renderDecisions(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace)
  // 주소가 같은 후보는 이름이 달라 미리 고르지 않는다.
  expect(screen.getByText('선택한 0곳 연결')).toBeDisabled()
  fireEvent.click(screen.getByRole('checkbox', { name: /공고로 0/ }))
  fireEvent.click(screen.getByRole('checkbox', { name: /공고로 1/ }))
  fireEvent.click(screen.getByText('선택한 2곳 연결'))
  await waitFor(() => expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([1, 2, null]))
})

it('이름이 같은 단지가 하나뿐이면 미리 골라 한 번에 잇고, 같은 단지를 가리키는 두 단지는 고르지 않는다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const ids = [1, 5, 5]
  const complexes = names.map((name, index): ComplexResolution => ({
    sheetName: name, name, address: null, totalHouseholdCount: null, agencyComplex: null,
    outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: null,
    candidates: [{ housingComplexId: ids[index], name, roadAddress: '등록로 ' + index, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: true }],
  }))
  api.getManagementPage.mockResolvedValue({ items: [] })
  api.getManagementDetail.mockRejectedValueOnce(new Error('조회 실패')).mockResolvedValue({ data: {} })
  api.requestManagementApi.mockResolvedValue([])
  const state = renderDecisions(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace)

  fireEvent.click(screen.getByRole('button', { name: '선택한 1곳 연결' }))
  expect(await screen.findByText(/불러오지 못해 연결하지 않았습니다/)).toBeVisible()
  expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([null, null, null])

  fireEvent.click(screen.getByRole('button', { name: '선택한 1곳 연결' }))
  await waitFor(() => expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([1, null, null]))
})

it('등록된 단지가 없는 단지들은 공고문 주소가 한 곳으로 정해질 때만 함께 등록해 잇고, 나머지는 이유와 함께 남긴다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const complexes = names.map((name, index): ComplexResolution => ({ sheetName: name, name, address: `새길 ${index}`, totalHouseholdCount: 100 + index, agencyComplex: null,
    outcome: 'NEW', housingComplexId: null, housingComplexName: null, reason: null, candidates: [] }))
  const place = { roadAddress: '새길 0 (첨단동)', jibunAddress: '', pnu: '1114010100100010000', legalDongCode: '1114010100', provinceCode: '11', cityCountyDistrictCode: '11140',
    latitude: 37.56789012, longitude: 126.97801234, matchesKeyword: true, registeredComplexes: [] }
  lookup.lookupAddresses.mockImplementation(async (address: string) => {
    if (address === '새길 0') return [place]
    if (address === '새길 1') return [{ ...place, registeredComplexes: [{ housingComplexId: 7, name: '이미 있는 단지', roadAddress: null, rentalType: null }] }]
    throw new Error('주소 검색을 사용할 수 없습니다.')
  })
  registration.createHousingComplex.mockResolvedValue({ housingComplexId: 99, name: names[0] })
  api.getManagementPage.mockResolvedValue({ items: [] })
  const registering = vi.fn(), state = renderDecisions(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace, registering)
  const panel = within(screen.getByRole('region', { name: '새 단지 함께 등록' }))
  await lookUpAll()
  const register = panel.getByRole('button', { name: '선택한 1곳 등록하고 연결' })
  expect(panel.getByText(/이미 있는 단지 있음/)).toBeVisible()
  expect(panel.getByText(/주소 검색을 사용할 수 없습니다/)).toBeVisible()
  expect(registration.createHousingComplex).not.toHaveBeenCalled()

  fireEvent.click(register)
  await waitFor(() => expect(names.map(name => state.latest.complexes[name].housingComplexId)).toEqual([99, null, null]))
  await waitFor(() => expect(registering.mock.calls).toEqual([[true], [false]]))
  expect(registration.createHousingComplex).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ name: names[0], rentalType: 'NATIONAL_RENTAL', agencyCode: 'LH', totalHouseholdCount: 100,
    address: expect.objectContaining({ roadAddress: '새길 0 (첨단동)', pnu: '1114010100100010000', latitude: 37.56789, longitude: 126.978012 }) }))
})

/** 등록된 단지가 없고 공고문에 주소가 있는 광주첨단 단지 세 곳. 단지마다 필지를 하나씩 찾는다. */
function newComplexes(pnus: string[]) {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const complexes = names.map((name, index): ComplexResolution => ({ sheetName: name, name, address: `새길 ${index}`, totalHouseholdCount: null, agencyComplex: null,
    outcome: 'NEW', housingComplexId: null, housingComplexName: null, reason: null, candidates: [] }))
  lookup.lookupAddresses.mockImplementation(async (address: string) => { const pnu = pnus[Number(address.split(' ')[1])]; return pnu ? [{ roadAddress: address, jibunAddress: '', pnu,
    legalDongCode: '1114010100', provinceCode: '11', cityCountyDistrictCode: '11140', latitude: 37.5, longitude: 126.9, matchesKeyword: true, registeredComplexes: [] }] : [] })
  api.getManagementPage.mockResolvedValue({ items: [] })
  let review = createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] })
  const onChange = vi.fn((next: Review) => { review = next; show() })
  const view = render(<div />)
  const show = () => view.rerender(<ComplexDecisions review={review} workspace={workspace} onChange={onChange} />)
  show()
  return { names, view, onChange, latest: () => review, change: (next: (current: Review, workspace: JsonWorkspace) => Review) => act(() => { review = next(review, workspace); show() }) }
}
const linkTo = (key: string, id: number, pnu = '') => (review: Review, workspace: JsonWorkspace) => applyComplexLink(review, workspace, key, { id, name: '직접 고른 단지', created: false, pnu, housingTypes: [] })
async function lookUpAll() {
  vi.useFakeTimers()
  try {
    fireEvent.click(screen.getByRole('button', { name: '공고문 주소로 찾기' }))
    await act(() => vi.advanceTimersByTimeAsync(10_000))
  } finally { vi.useRealTimers() }
  expect(screen.queryByRole('button', { name: /확인 중/ })).not.toBeInTheDocument()
}

it('같은 필지로 찾은 두 단지는 하나를 먼저 정한 뒤에도 나머지를 함께 등록하지 않는다', async () => {
  const same = '1114010100100010000', { names, change } = newComplexes([same, same, '1114010100100020000'])
  await lookUpAll()
  expect(screen.getAllByText(/같은 주소의 단지가 또 있음/)).toHaveLength(2)
  change(linkTo(names[0], 99, same))
  expect(screen.getByText(/같은 주소의 단지가 또 있음/)).toBeVisible()
  expect(screen.getByRole('button', { name: '선택한 1곳 등록하고 연결' })).toBeEnabled()
})
it('함께 등록하는 사이 정한 단지는 새로 만들지 않고 그 연결을 남기며, 등록하는 동안 다른 단지 조작을 막는다', async () => {
  const { names, change, latest } = newComplexes(['1114010100100010000', '1114010100100020000'])
  await lookUpAll()
  let finish: (value: { housingComplexId: number; name: string }) => void = () => {}
  registration.createHousingComplex.mockImplementationOnce(() => new Promise(done => { finish = done }))
  fireEvent.click(screen.getByRole('button', { name: '선택한 2곳 등록하고 연결' }))
  await waitFor(() => expect(registration.createHousingComplex).toHaveBeenCalledTimes(1))
  expect(screen.getByRole('group', { name: `PDF 단지 ${names[1]}` }).closest('[inert]')).not.toBeNull()
  change(linkTo(names[1], 55))
  await act(async () => finish({ housingComplexId: 99, name: names[0] }))
  await waitFor(() => expect(names.map(name => latest().complexes[name].housingComplexId)).toEqual([99, 55, null]))
  expect(registration.createHousingComplex).toHaveBeenCalledTimes(1)
  expect(screen.getByRole('group', { name: `PDF 단지 ${names[1]}` }).closest('[inert]')).toBeNull()
})
it('여러 단지를 묶은 이름은 주소가 있어도 함께 등록할 곳에 넣지 않는다', async () => {
  const names = ['강일지구 - 강일리버파크 2,3,4단지', '천왕연지타운1·2단지', '가 단지', '나 단지'], response = sheetResponse('', names.map(() => ({ name: '59', area: 59.9, count: 1 })))
  response.data.supplySheet.housingTypes.forEach((type, at) => { type.complexName = names[at] })
  const { workspace } = scenario('hansville'), complexes = names.map((name, at): ComplexResolution => ({ sheetName: name, name, address: `새길 ${at}`, totalHouseholdCount: null, agencyComplex: null,
    outcome: 'NEW', housingComplexId: null, housingComplexName: null, reason: null, candidates: [] }))
  lookup.lookupAddresses.mockImplementation(async (address: string) => [{ roadAddress: address, jibunAddress: '', pnu: `111401010010001000${address.at(-1)}`, legalDongCode: '1114010100', provinceCode: '11',
    cityCountyDistrictCode: '11140', latitude: 37.5, longitude: 126.9, matchesKeyword: true, registeredComplexes: [] }])
  api.getManagementPage.mockResolvedValue({ items: [] })
  registration.createHousingComplex.mockImplementation(async (input: { name: string }) => ({ housingComplexId: 99, name: input.name }))
  renderDecisions(createReview(extractionOf(response), workspace, {}, { complexes, missingFromSheet: [] }), workspace)
  await lookUpAll()
  fireEvent.click(screen.getByRole('button', { name: '선택한 2곳 등록하고 연결' }))
  await waitFor(() => expect(registration.createHousingComplex.mock.calls.map(([input]) => (input as { name: string }).name)).toEqual(['가 단지', '나 단지']))
})
it('등록 응답 전에 화면을 떠나면 그 사이 고친 검토를 옛 값으로 덮지 않는다', async () => {
  const { view, onChange } = newComplexes(['1114010100100010000', '1114010100100020000'])
  await lookUpAll()
  let finish: (value: { housingComplexId: number; name: string }) => void = () => {}
  registration.createHousingComplex.mockImplementationOnce(() => new Promise(done => { finish = done }))
  fireEvent.click(screen.getByRole('button', { name: '선택한 2곳 등록하고 연결' }))
  await waitFor(() => expect(registration.createHousingComplex).toHaveBeenCalledTimes(1))
  view.unmount()
  await act(async () => finish({ housingComplexId: 99, name: '새 단지' }))
  expect(onChange).not.toHaveBeenCalled()
  expect(registration.createHousingComplex).toHaveBeenCalledTimes(1)
})
it('공고문 주소가 있는데 이름만 같은 단지와 다른 단지가 이미 이은 단지는 미리 고르지 않고, 두 주소를 함께 보인다', async () => {
  const { extraction, workspace } = scenario('gwangju')
  const names = [...new Set(extraction.sheet.housingTypes.map(type => type.complexName!))]
  const addresses = [null, '부산광역시 어느동 1', null], ids = [5, 6, 5]
  const complexes = names.map((name, index): ComplexResolution => ({ sheetName: name, name, address: addresses[index], totalHouseholdCount: null, agencyComplex: null,
    outcome: 'CHOOSE', housingComplexId: null, housingComplexName: null, reason: null,
    candidates: [{ housingComplexId: ids[index], name, roadAddress: `서울특별시 등록로 ${index}`, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: true }] }))
  api.getManagementPage.mockResolvedValue({ items: [] })
  renderDecisions(linkTo(names[0], 5)(createReview(extraction, workspace, {}, { complexes, missingFromSheet: [] }), workspace), workspace)
  const panel = within(screen.getByRole('region', { name: '여러 단지 함께 연결' }))
  expect(panel.getAllByRole('checkbox', { checked: false })).toHaveLength(2)
  expect(panel.getByText(`${names[1]} · 부산광역시 어느동 1`)).toBeVisible()
  expect(panel.getByText(/서울특별시 등록로 1/)).toBeVisible()
  fireEvent.click(panel.getByRole('checkbox', { name: new RegExp(names[2]) }))
  expect(panel.getByRole('alert')).toHaveTextContent('한 단지를 두 곳에 연결할 수 없습니다.')
  expect(panel.getByRole('button', { name: /곳 연결$/ })).toBeDisabled()
})

/** 이름이 모두 다른, 아직 정하지 않은 단지들 */
function undecidedComplexes(names: string[]) {
  const response = sheetResponse('', names.map(name => ({ name: '59', area: 59.9, count: name.length })))
  response.data.supplySheet.housingTypes.forEach((type, at) => { type.complexName = names[at] })
  const { workspace } = scenario('hansville')
  return { workspace, review: createReview(extractionOf(response), workspace, {}) }
}
it('여러 단지를 묶은 이름은 번호를 뗀 이름으로 기존 단지를 찾고, 결과가 없어도 새 단지 등록을 대신 열지 않는다', async () => {
  const { review, workspace } = undecidedComplexes(['강일지구 - 강일리버파크 2,3,4단지'])
  api.getManagementPage.mockResolvedValue({ items: [] })
  render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  expect(await screen.findByText(/여러 단지를 묶은 이름입니다/)).toBeVisible()
  await waitFor(() => expect(api.getManagementPage).toHaveBeenCalled())
  expect(api.getManagementPage.mock.calls[0].map(String).map(decodeURIComponent).join(' ')).toMatch(/=강일리버파크(&|$)/)
  expect(screen.getByRole('textbox', { name: /검색/ })).toHaveValue('강일리버파크')
  await act(async () => {})
  expect(screen.queryByRole('group', { name: '주택형 1 새 단지 등록' })).not.toBeInTheDocument()
})
it('단지가 많으면 정하지 않은 단지를 확인 뒤 한 번에 삭제하고, 정한 단지는 남기며 단지마다 되돌릴 수 있다', async () => {
  const names = Array.from({ length: 9 }, (_, at) => `단지${at + 1}`), { review: original, workspace } = undecidedComplexes(names)
  let latest = applyComplexLink(original, workspace, '단지1', { id: 99, name: '정한 단지', pnu: '1114010100100010000', created: false, types: [] } as never)
  function Test() {
    const [review, setReview] = useState(latest)
    return <ComplexDecisions review={review} workspace={workspace} onChange={next => { latest = next; setReview(next) }} />
  }
  render(<Test />)
  const row = screen.getByText('아직 정하지 않은 단지 8곳').parentElement!
  fireEvent.click(within(row).getByRole('button', { name: '모두 삭제' }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: '취소' }))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(assembledTypes(latest)).toEqual(names)
  fireEvent.click(within(row).getByRole('button', { name: '모두 삭제' }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: '모두 삭제' }))
  await waitFor(() => expect(assembledTypes(latest)).toEqual(['단지1']))
  fireEvent.click(screen.getByTitle('단지3 단지 되돌리기'))
  expect(assembledTypes(latest)).toEqual(['단지1', '단지3'])
})
it.each([[true, '지구 이름'], [false, '없음']])('지구 이름을 뗀 이름으로 찾지 못하면 앞쪽 지구 이름으로 한 번 더 찾고, 그래도 없을 때만 새 단지 등록을 연다(%s)', async found => {
  const { review, workspace } = undecidedComplexes(['세곡2지구3단지 ·레미안포레'])
  api.getManagementPage.mockImplementation(async (_kind: string, params: URLSearchParams) => ({ items: found && params.get('keyword') === '세곡2지구3단지' ? [{ id: 7, name: '세곡2지구3단지(래미안포레)', subtitle: '', rental: null }] : [] }))
  render(<ComplexDecisions review={review} workspace={workspace} onChange={vi.fn()} />)
  if (found) {
    expect(await screen.findByText('세곡2지구3단지(래미안포레)')).toBeVisible()
    expect(screen.getByRole('button', { name: '새 단지 등록' })).toHaveAttribute('aria-pressed', 'false')
  } else {
    expect(await screen.findByText(/‘레미안포레’ 검색 결과가 없습니다/)).toBeVisible()
    expect(screen.getByRole('button', { name: '새 단지 등록' })).toHaveAttribute('aria-pressed', 'true')
  }
})
it('모두 삭제를 확인하는 사이 단지 찾기가 정한 단지는 삭제하지 않는다', async () => {
  const names = Array.from({ length: 9 }, (_, at) => `단지${at + 1}`), { review, workspace } = undecidedComplexes(names), onChange = vi.fn()
  const { rerender } = render(<ComplexDecisions review={review} workspace={workspace} onChange={onChange} />)
  fireEvent.click(within(screen.getByText('아직 정하지 않은 단지 9곳').parentElement!).getByRole('button', { name: '모두 삭제' }))
  const dialog = await screen.findByRole('dialog')
  const found = applyComplexLink(review, workspace, '단지1', { id: 99, name: '정한 단지', pnu: '1114010100100010000', created: false, types: [] } as never)
  rerender(<ComplexDecisions review={found} workspace={workspace} onChange={onChange} />)
  fireEvent.click(within(dialog).getByRole('button', { name: '모두 삭제' }))
  await waitFor(() => expect(onChange).toHaveBeenCalledTimes(1))
  const next = onChange.mock.calls[0][0] as Review
  expect(assembledTypes(next)).toEqual(['단지1'])
  expect(next.complexes['단지1'].housingComplexId).toBe(99)
})
const assembledTypes = (review: Review) => review.extraction.sheet.housingTypes.flatMap((type, at) => removedType(review, at) ? [] : [type.complexName])
