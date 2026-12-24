import { useState } from 'react'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, it, vi } from 'vitest'
import { ReviewSupply, SupplyStatus } from './ReviewSupply'
import { daegu, extractionOf, gwangjuLinked, linkedResolutions, rowsSheet, savedSheet, scenario, sheetResponse, workspaceOf } from './fixtures/workspace'
import fixtures from './fixtures/scenarios.json'
import type { Extraction } from './extraction'
import { addTargets, addHousingType, assembledSheet, createReview, decideComplex, editCell, missingTypes, pendingItems, rebaseReview, targetName, type Review, type ReviewFilter } from './review'
import { setMoney, setOwnCount } from './supplyTableModel'
import { orderedGroups } from '../supply/targetGroups'
import type { PdfNumber } from './pdfNumbers'
import { copiedUnitType, pdfNumberEvent } from './usePdfNumberPick'

const hansvilleLinked = (extracted: Extraction) => savedSheet(extracted, { id: 3055, name: '익산한스빌' })

function renderSupply(found: ReturnType<typeof scenario>, prepare: (review: Review) => void = () => {}, { filter = 'all' as ReviewFilter, warnings = [] as string[], waitlistOnly = false, jeonse = false } = {}) {
  const { review, workspace, housing } = found
  prepare(review)
  const changed = vi.fn<(review: Review) => void>(), moved = vi.fn<(target: string) => void>(), evidence = vi.fn()
  function Test() {
    const [current, setCurrent] = useState(review)
    return <ReviewSupply review={current} workspace={workspace} housing={housing} complexes={{}} filter={filter} warnings={warnings} waitlistOnly={waitlistOnly} jeonse={jeonse} empty="없음"
      onChange={next => { setCurrent(next); changed(next) }} onEvidence={evidence} onJump={moved} />
  }
  render(<MemoryRouter><Test /></MemoryRouter>)
  /** 마지막으로 바뀐 검토. 아직 바꾸지 않았으면 처음 검토다. */
  const latest = () => changed.mock.lastCall?.[0] ?? review
  return { changed, moved, evidence, latest, saved: () => assembledSheet(latest(), workspace) }
}
const headerOf = (name: string) => screen.getAllByRole('rowheader').find(header => header.querySelector('strong')?.textContent === name)!
/** 주택형 이름을 눌러 그 주택형의 값 창을 연다. */
const openDetail = (name: string) => fireEvent.click(within(headerOf(name)).getByRole('button', { name: /주택형 값$/ }))

it('단지 정하기에서 기존 연결도 변경할 수 있고 열기만 해서는 연결이 바뀌지 않는다', () => {
  const { changed } = renderSupply(scenario('gwangju', undefined, undefined, gwangjuLinked()))
  const list = within(screen.getByRole('region', { name: 'PDF 단지 정하기' }))
  for (const [block, count] of [[1, 1], [2, 2], [3, 4]]) {
    const group = list.getByRole('group', { name: `PDF 단지 첨단H-${block}BL` })
    expect(group).toHaveTextContent(`광주첨단H-${block}BL`)
    expect(group).toHaveTextContent(`주택형 ${count}개`)
    expect(group).toHaveTextContent(block === 1 ? '자동 연결' : '기존 연결')
    expect(within(group).getByRole('button', { name: '변경' })).toBeEnabled()
  }
  expect(changed).not.toHaveBeenCalled()
})

it('공급표의 주택형에서 대상별 줄을 열지 않고 해당 공고문 근거로 이동한다', () => {
  const { evidence, changed } = renderSupply(scenario('gwangju'))
  fireEvent.click(headerOf('39(창업인)'))
  expect(evidence).toHaveBeenCalledTimes(1)
  expect(evidence).toHaveBeenCalledWith(expect.objectContaining({ path: 'housingTypes[0]', page: 2 }), expect.anything())
  expect(changed).not.toHaveBeenCalled()
})

it('이전 PDF 보정에서 고른 단지 화면 가격은 확인 필요 필터에서도 주택형 값 창에 보이고, 지금 값 유지를 고르면 확인을 마친다', () => {
  // 26A는 단지 주택타입 10353에 연결돼 있고, 그 가격은 이전 PDF 보정에서 고른 공고문 값이다.
  const linkedType = (extracted: Extraction) => { const sheet = hansvilleLinked(extracted); sheet.housingTypes[0] = { ...sheet.housingTypes[0], housingTypeId: 10353 }; return sheet }
  const { latest } = renderSupply(scenario('hansville', undefined, linkedType), review => {
    review.rows[0].candidates = review.rows[0].candidates.map(type => type.id === 10353 ? { ...type, basicDeposit: 1_000_000, basicMonthlyRent: 10_000, rentalConditionSource: 'ANNOUNCEMENT' as const } : type)
  }, { filter: 'pending' })
  // 확인이 걸린 주택형만 보이고, 주택형 칸 버튼이 확인 수를 알린다.
  expect(screen.getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)).toEqual(['26A'])
  fireEvent.click(within(headerOf('26A')).getByRole('button', { name: '대표 가격 선택' }))
  const price = screen.getByRole('region', { name: '주택형 1 단지 화면에 보일 가격' })
  expect(within(price).getByText('확인 필요')).toBeInTheDocument()
  expect(within(price).getByRole('combobox', { name: '주택형 1 가격으로 쓸 대상' })).toHaveValue('')
  expect(price).toHaveTextContent('지금 보이는 값: 보증금 1,000,000원 · 월 10,000원')
  expect(within(price).getByRole('option', { name: '지금 값 유지 · 보증금 1,000,000원 · 월 10,000원' })).toBeInTheDocument()
  fireEvent.click(within(price).getByRole('button', { name: '주택형 1 지금 값 유지' }))
  expect(latest().rows[0].priceTarget).toBeNull()
})

it('검토 화면에서 고른 가격 대상과 지금 값 유지를 저장할 선택으로 남긴다', () => {
  const { latest } = renderSupply(scenario('hansville', undefined, hansvilleLinked))
  openDetail('26A')
  const select = screen.getByRole('combobox', { name: '주택형 1 가격으로 쓸 대상' })
  fireEvent.change(select, { target: { value: '0' } })
  expect(latest().rows[0].priceTarget).toBe(0)
  expect(screen.getByText(/금액으로 정했습니다\./)).toBeVisible()
  expect(screen.queryByText(/주택타입 가격|#\d/)).not.toBeInTheDocument()
  fireEvent.change(select, { target: { value: '' } })
  expect(latest().rows[0].priceTarget).toBeNull()
})

it('AI 워커 경고는 필터와 관계없이 보이고, 화면 검산은 전체 보기에서만 보인다', () => {
  renderSupply(scenario('hansville'), review => { review.extraction.checks = ['화면 합계 검산 불일치'] }, { filter: 'pending', warnings: ['워커 경고'] })
  // 안내는 접힌 한 줄 요약으로 시작하고, 접혀 있어도 워커 경고 건수를 보인다.
  expect(screen.getByRole('list', { name: '안내 요약' })).toHaveTextContent('검산 확인 1건')
  expect(screen.queryByRole('note', { name: '검산 결과' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '안내 펼치기' }))
  const note = screen.getByRole('note', { name: '검산 결과' })
  expect(within(note).getByText('워커 경고')).toBeInTheDocument()
  expect(within(note).queryByText('화면 합계 검산 불일치')).not.toBeInTheDocument()
})

it('공급정보는 PDF 단지마다 구역과 공급표 하나를 위아래로 쌓아 보이고, 다른 단지의 주택형 값을 열어도 앞 주택형의 편집은 남는다', () => {
  renderSupply(scenario('gwangju'))
  const sections = screen.getAllByRole('region').filter(region => region.tagName === 'SECTION' && /공급정보$/.test(region.getAttribute('aria-label') ?? ''))
  expect(sections.map(section => section.getAttribute('aria-label'))).toEqual(['첨단H-1BL 공급정보', '첨단H-2BL 공급정보', '첨단H-3BL 공급정보'])
  expect(screen.getAllByRole('table').map(table => table.getAttribute('aria-label'))).toEqual(['첨단H-1BL 공급표', '첨단H-2BL 공급표', '첨단H-3BL 공급표'])
  expect(sections[2].querySelector('header')).toHaveTextContent(/^첨단H-3BL.*주택형 4개/)
  const rowNames = (table: HTMLElement) => within(table).getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)
  expect(rowNames(screen.getByRole('table', { name: '첨단H-1BL 공급표' }))).toEqual(['39(창업인)'])
  expect(rowNames(screen.getByRole('table', { name: '첨단H-3BL 공급표' })).length).toBe(4)
  expect(rowNames(screen.getByRole('table', { name: '첨단H-3BL 공급표' }))[0]).toBe('16(대학생,청년)')
  openDetail('39(창업인)')
  const choices = within(screen.getByRole('region', { name: '주택형 1 값' })).getByRole('group', { name: '주택형 1 주택형 반영 방법' })
  fireEvent.click(within(choices).getByRole('button', { name: '직접 입력' }))
  fireEvent.change(screen.getByRole('textbox', { name: '주택형 1 주택형 수정' }), { target: { value: '39 관리자' } })
  // 같은 이름의 주택형이 H-2BL에도 있어 H-3BL 표에서 고른다.
  fireEvent.click(within(within(screen.getByRole('table', { name: '첨단H-3BL 공급표' })).getAllByRole('rowheader')[0]).getByRole('button', { name: /주택형 값$/ }))
  expect(screen.queryByRole('region', { name: '주택형 1 값' })).not.toBeInTheDocument()
  expect(screen.getByRole('region', { name: '주택형 4 값' })).toBeVisible()
  openDetail('39 관리자')
  expect(screen.getByRole('textbox', { name: '주택형 1 주택형 수정' })).toHaveValue('39 관리자')
})

it('지금 공급표와 이름이 다른 PDF 주택형은 새 주택형으로 보이고, PDF에 없는 지금 주택형은 저장하면 지운다고 알린다', () => {
  const { review, workspace, housing } = daegu()
  const { changed } = renderSupply({ review, workspace, housing, extraction: review.extraction })
  const headers = screen.getAllByRole('rowheader')
  expect(headers[0]).toHaveTextContent('전용 51.98㎡')
  expect(headers).toHaveLength(3)
  for (const header of headers) expect(within(header).getByText('공고에 추가')).toBeVisible()
  // 공고문 PDF가 하나뿐이라 PDF에 없는 단지는 기본으로 지우고, 그 주택형은 단지 안내에서만 알린다.
  const summary = within(screen.getByRole('list', { name: '안내 요약' }))
  expect(summary.getByText('이 PDF에 없는 단지 1곳 삭제')).toBeVisible()
  expect(summary.getByText('PDF에 없는 주택형 1개 삭제')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '안내 펼치기' }))
  // PDF에 없는 주택형은 기본으로 지우고, 주택형마다 그대로 두기를 고를 수 있다.
  const keep = within(screen.getByRole('group', { name: 'PDF에 없는 주택형' })).getByRole('checkbox', { name: '대구테크노폴리스4 · 공공임대 그대로 두기' })
  expect(keep).not.toBeChecked()
  fireEvent.click(keep)
  expect(changed).toHaveBeenLastCalledWith(expect.objectContaining({ keepTypes: [expect.any(String)] }))
  expect(summary.getByText('PDF에 없는 주택형 1개 그대로 둠')).toBeVisible()
  expect(screen.getByRole('checkbox', { name: '다른 단지 주택형 1개 지우기' })).toBeChecked()
  // 주택타입을 고르게 하지 않고 저장할 때 같은 이름·면적의 단지 주택타입에 연결한다고 미리 알린다.
  fireEvent.click(within(screen.getAllByRole('rowheader')[0]).getByRole('button', { name: /주택형 값$/ }))
  expect(screen.getByRole('region', { name: '주택형 1 값' })).toHaveTextContent("연결 주택타입: 저장하면 '51A'(전용 51.98㎡)에 연결합니다.")
})

it('공고문 PDF가 둘이면 이 PDF에 없는 단지는 그대로 둔다고 알리고, 단지마다 지우기를 고르면 지울 주택형에 더한다', () => {
  const { review, workspace, housing } = daegu()
  workspace.detail.attachments = [{ attachmentId: 1, fileName: '대구 공고문.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: '다른 단지 공고문.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }]
  const { changed } = renderSupply({ review, workspace, housing, extraction: review.extraction })
  const summary = within(screen.getByRole('list', { name: '안내 요약' }))
  expect(summary.getByText('이 PDF에 없는 단지 1곳 그대로 둠')).toBeVisible()
  expect(summary.getByText('PDF에 없는 주택형 1개 삭제')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '안내 펼치기' }))
  // 그대로 두는 단지 안내는 경고가 아닌 결정 상태로 보인다.
  expect(screen.getByRole('group', { name: '이 PDF에 없는 단지' })).toHaveAttribute('data-tone', 'info')
  fireEvent.click(within(screen.getByRole('group', { name: '이 PDF에 없는 단지' })).getByRole('checkbox', { name: '다른 단지 주택형 1개 지우기' }))
  expect(changed).toHaveBeenLastCalledWith(expect.objectContaining({ removeComplexes: { 'n:다른 단지': true } }))
  expect(summary.getByText('이 PDF에 없는 단지 1곳 삭제')).toBeVisible()
  expect(screen.getByRole('group', { name: '이 PDF에 없는 단지' })).toHaveAttribute('data-tone', 'warning')
  // 지우기로 고른 단지의 주택형은 PDF에서 빠진 주택형 안내에 겹쳐 세지 않는다.
  expect(summary.getByText('PDF에 없는 주택형 1개 삭제')).toBeVisible()
  expect(within(screen.getByRole('group', { name: 'PDF에 없는 주택형' })).getAllByRole('listitem').map(item => item.textContent)).toEqual(['대구테크노폴리스4 · 공공임대 그대로 두기'])
})

it('공고문 PDF 하나에 신청서 양식·정정 공고 PDF가 더 있어도 공고문 PDF는 하나로 보고, 이 PDF에 없는 단지를 기본으로 지운다', () => {
  const { review, workspace, housing } = daegu()
  workspace.detail.attachments = [{ attachmentId: 1, fileName: '대구 공고문.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: '신청서 양식.pdf', fileType: 'REFERENCE', fileUrl: '' },
    { attachmentId: 3, fileName: '정정 공고.pdf', fileType: 'CORRECTION', fileUrl: '' }]
  renderSupply({ review, workspace, housing, extraction: review.extraction })
  expect(within(screen.getByRole('list', { name: '안내 요약' })).getByText('이 PDF에 없는 단지 1곳 삭제')).toBeVisible()
})

it('금액은 표 칸에 세 자리마다 쉼표를 넣어 보이고, 고치는 동안에도 쉼표를 유지한다', () => {
  renderSupply(scenario('gwangju'))
  expect(screen.getAllByDisplayValue('41,848,000').length).toBeGreaterThan(0)
  expect(screen.queryByDisplayValue('41848000')).not.toBeInTheDocument()
  const input = screen.getAllByDisplayValue('41,848,000')[0]
  fireEvent.focus(input)
  expect(input).toHaveValue('41,848,000')
  fireEvent.blur(input)
  expect(input).toHaveValue('41,848,000')
})

it('공급대상 이름을 읽지 못한 칸은 비어 확인 필요로 보이고, 이름을 넣으면 확인이 풀려 저장 값에 남는다', () => {
  const found = scenario('hansville', undefined, hansvilleLinked)
  found.review.labels[0].cells = found.review.labels[0].cells.map(cell => cell.field === 'label' ? { ...cell, value: '', before: null, selected: true } : cell)
  const { latest, saved } = renderSupply(found)
  const name = screen.getByRole('textbox', { name: '26A 공급대상 1 이름' })
  expect(name).toHaveValue('')
  expect(name).toHaveAttribute('data-pending', 'true')
  expect(pendingItems(latest()).map(item => item.id)).toContain('target:0:0')
  fireEvent.change(name, { target: { value: '관리자 입력 대상' } })
  expect(screen.getByRole('textbox', { name: '26A 공급대상 1 이름' })).not.toHaveAttribute('data-pending')
  expect(pendingItems(latest()).map(item => item.id)).not.toContain('target:0:0')
  expect(saved().targets.map(target => target.label)).toContain('관리자 입력 대상')
})

it('지금 이름이 없는 공급대상은 아직 고르지 않은 PDF 이름을 확인 필요로 두고, 칸을 고르면 공고문 값 고르기를 보여 준다', () => {
  // 지금 공급표 대상과 짝이 안 지어지고 근거도 없어 확인을 기다리는 PDF 이름이다.
  const found = scenario('hansville', undefined, hansvilleLinked)
  found.review.labels[0].cells = found.review.labels[0].cells.map(cell => cell.field === 'label'
    ? { ...cell, value: '신혼부부 한부모가족', before: null, selected: false, state: 'confirm' as const, extracted: { ...cell.extracted, value: '신혼부부 한부모가족', state: 'confirm' as const } } : cell)
  const { latest } = renderSupply(found)
  const name = screen.getByRole('textbox', { name: '26A 공급대상 1 이름' })
  expect(name).toHaveAttribute('data-pending', 'true')
  expect(pendingItems(latest()).map(item => item.id)).toContain('target:0:0')
  fireEvent.focus(name)
  const choices = within(screen.getByRole('note')).getByRole('group', { name: /값 고르기$/ })
  fireEvent.click(within(choices).getByRole('button', { name: '공고문 값 신혼부부 한부모가족 · 권장' }))
  expect(screen.getByRole('textbox', { name: '26A 공급대상 1 이름' })).toHaveValue('신혼부부 한부모가족')
  expect(pendingItems(latest()).map(item => item.id)).not.toContain('target:0:0')
})

it('면적만 적힌 주택형 표기는 확인 필요로 보이며 PDF 추출값을 고를 수 있고, 찾지 못한 전환보증금은 전환보증금 칸을 열어 비워 둘 수 있다', () => {
  const extraction = structuredClone(fixtures.gongju.extraction)
  extraction.data.supplySheet.housingTypes[0].name = '26.37'
  const read = scenario('gongju', extraction)
  const review = decideComplex(read.review, '공주옥룡1', { ...read.review.complexes['공주옥룡1'], housingComplexId: 2467, housingComplexName: '공주옥룡1', supplyPnu: '1111010100', category: 'RESUPPLY', chosen: true }, read.housing[2467])
  // 이 단지에 전용 26.37㎡ 주택타입은 '26' 하나다.
  review.rows[0].candidates = review.rows[0].candidates.filter(type => type.id !== 8576)
  const { latest } = renderSupply({ ...read, review })
  openDetail('26.37')
  const detail = screen.getByRole('region', { name: '주택형 1 값' })
  expect(within(detail).getByText('연결 주택타입: 주택형 표기를 정하면 연결할 주택타입을 알려 줍니다.')).toBeVisible()
  expect(within(detail).getByText(/면적만 적힌 표기입니다/)).toBeVisible()
  const choices = within(detail).getByRole('group', { name: '주택형 1 주택형 반영 방법' })
  expect(within(choices).getByRole('button', { name: 'PDF 추출값 사용' })).toBeEnabled()
  fireEvent.click(within(choices).getByRole('button', { name: 'PDF 추출값 사용' }))
  expect(latest().rows[0].cells.find(cell => cell.field === 'name')).toMatchObject({ value: '26.37', selected: true })
  expect(within(screen.getByRole('region', { name: '주택형 1 값' })).getByText("연결 주택타입: 저장하면 '26'(전용 26.37㎡)에 연결합니다.")).toBeVisible()
  // 공고문에서 찾지 못한 전환보증금은 칸이 처음에는 없고, 칸 보이기를 눌러야 나온다.
  expect(screen.queryByRole('columnheader', { name: '전환보증금' })).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '전환보증금 칸 보이기' }))
  expect(screen.getByRole('columnheader', { name: '전환보증금' })).toBeVisible()
  const converted = screen.getAllByRole('textbox', { name: /전환보증금$/ })
  expect(converted.length).toBeGreaterThan(0)
  for (const input of converted) expect(input).toHaveValue('')
  fireEvent.focus(converted[0])
  expect(within(screen.getByRole('note')).getByText('공고문에서 찾지 못한 값입니다. 공고문에 없는 항목이면 비워 두면 됩니다.')).toBeVisible()
})

it('다른 주택형과 함께 쓰는 모집 수는 표에서 이어진 줄의 한 칸으로 합쳐 보이고, 고치면 함께 쓰는 모든 주택형의 저장 수가 한 번에 바뀐다', () => {
  const { saved } = renderSupply(scenario('hansville', undefined, hansvilleLinked))
  const inputs = screen.getAllByRole('textbox', { name: /모집 수$/ })
  expect(inputs.map(input => [input.getAttribute('aria-label'), (input as HTMLInputElement).value])).toEqual([['26A 함께 쓰는 모집 수', '170']])
  expect(screen.getByRole('button', { name: '26A·26B 함께. 모집 대상 묶기' }).closest('td')).toHaveAttribute('rowspan', '2')
  fireEvent.change(inputs[0], { target: { value: '150' } })
  expect(saved().quotas.map(quota => [quota.kind, quota.count, quota.members])).toEqual([['WINNER', 150, ['cell:1', 'cell:2']]])
})

it('단지를 정하지 않은 주택형은 주택형 칸에 단지 정하기가 필요하다고 알리고, 확인 필요 필터에서도 단지 정하기를 숨기지 않으며, 값 창에서 단지 정하기로 옮긴다', () => {
  const { moved } = renderSupply(scenario('gwangju'), undefined, { filter: 'pending' })
  expect(screen.getByRole('region', { name: 'PDF 단지 정하기' })).toBeVisible()
  const header = screen.getAllByRole('rowheader')[0]
  expect(header).toHaveTextContent('단지를 정해야 저장됩니다')
  fireEvent.click(within(header).getByRole('button', { name: /주택형 값$/ }))
  fireEvent.click(screen.getByRole('button', { name: '단지 정하기로 이동' }))
  expect(moved).toHaveBeenLastCalledWith('complex')
})

it.each(['all', 'changed'] as const)('%s 필터에서 주택형의 첫 확인 항목과 남은 건수를 표시하고, 누르면 해당 값을 먼저 보여 준다', filter => {
  let first = ''
  renderSupply(scenario('hansville', undefined, hansvilleLinked), review => {
    const cells = review.rows[0].cells.filter(cell => !cell.locked && ['name', 'exclusiveArea'].includes(cell.field))
    for (const cell of cells) { cell.mode = 'extracted'; cell.reviewed = false; cell.state = 'confirm'; cell.extracted = { ...cell.extracted, state: 'confirm' } }
    first = cells[0].path
    if (filter === 'changed') {
      for (const row of review.rows) row.cells.find(cell => cell.field === 'supplyArea')!.extracted.state = 'changed'
    }
  }, { filter })
  const button = within(headerOf('26A')).getByRole('button', { name: '주택형명 확인 외 1건' })
  expect(button).toHaveAttribute('data-pending', 'true')
  expect(within(headerOf('26B')).getByRole('button', { name: '26B 주택형 값' })).not.toHaveAttribute('data-pending')
  fireEvent.click(button)
  const target = document.querySelector(`[data-review-id="cell:${first}"]`)
  expect(target).toHaveAttribute('data-pending', 'true')
  const detail = within(screen.getByRole('region', { name: '주택형 1 값' }))
  const choices = detail.getByRole('group', { name: '주택형 1 주택형 반영 방법' })
  fireEvent.click(within(choices).getByRole('button', { name: '기존 값 사용' }))
  expect(within(headerOf('26A')).getByRole('button', { name: '전용면적 확인' })).toBeVisible()
  expect(detail.getByRole('group', { name: /전용면적.*반영 방법/ })).toBeVisible()
})

it('단지 주택타입 여럿을 함께 모집하는 PDF 주택형은 값 창에 묶은 주택타입을 보인다', () => {
  renderSupply(scenario('hansville'), review => {
    const [first, second] = review.extraction.sheet.housingTypes
    first.houseTypes = [{ name: '26A·26C', exclusiveArea: 26.73, supplyArea: null }, { name: '26B', exclusiveArea: 26.81, supplyArea: null }]
    // 주택형 표기와 같은 주택타입 하나뿐이면 묶은 것이 없다.
    second.houseTypes = [{ name: second.name, exclusiveArea: second.exclusiveArea, supplyArea: null }]
  })
  openDetail('26A')
  expect(screen.getByText('함께 모집하는 단지 주택타입: 26A·26C(전용 26.73㎡), 26B(전용 26.81㎡)')).toBeVisible()
  openDetail('26B')
  expect(screen.queryByText(/함께 모집하는 단지 주택타입/)).not.toBeInTheDocument()
})

it('공급대상 분류는 분류·신청 조건 창에서 여러 개 고르고, 고친 분류는 칸의 칩과 검토 저장 값에 고쳤다는 표시와 함께 남는다', () => {
  const found = scenario('hansville')
  const { latest } = renderSupply(found)
  const before = found.review.labels[0].groups
  const chip = screen.getAllByRole('button', { name: '일반 분류·신청 조건 고치기' })[0]
  fireEvent.click(chip)
  const dialog = screen.getByRole('dialog', { name: '일반 분류·신청 조건' })
  fireEvent.click(within(dialog).getByRole('button', { name: '주거약자용' }))
  fireEvent.click(within(dialog).getByRole('button', { name: '청년' }))
  const saved = latest().labels.find(label => label.target === 0)!
  expect(saved.groups).toEqual(orderedGroups([...before, 'YOUTH', 'HOUSING_VULNERABLE']))
  expect(saved.groupsEdited).toBe(true)
  expect(within(dialog).getByRole('button', { name: '청년' })).toHaveAttribute('aria-pressed', 'true')
  expect(screen.getAllByRole('button', { name: '일반 분류·신청 조건 고치기' })[0]).toHaveTextContent('청년')
})

it('다른 주택형과 함께 쓰는 모집 수만 있는 주택형은 모집수를 미확인이 아니라 함께 쓰는 수로 보이고, 단지 모집 합에는 그 수를 한 번만 더한다', () => {
  renderSupply(scenario('hansville'))
  expect(screen.getByRole('textbox', { name: '26A 함께 쓰는 모집 수' })).toHaveValue('170')
  expect(screen.queryByRole('textbox', { name: /26B.*모집 수$/ })).not.toBeInTheDocument()
  expect(screen.getByRole('region', { name: '익산한스빌 공급정보' }).querySelector('header')).toHaveTextContent('주택형 2개 · 모집 합 170')
})

it('주택형 모집수와 함께 쓰는 수가 함께 있어도 표에는 함께 쓰는 수 하나만 보이고 단지 합에는 한 번만 더하며, 주택형 모집수는 값 창에 남는다', () => {
  renderSupply(scenario('hansville'), review => {
    Object.assign(review.rows[0].cells.find(cell => cell.field === 'count')!, { before: 12, selected: false })
  })
  expect(screen.getAllByRole('textbox', { name: /모집 수$/ })).toHaveLength(1)
  expect(screen.getByRole('textbox', { name: '26A 함께 쓰는 모집 수' })).toHaveValue('170')
  expect(screen.getByRole('region', { name: '익산한스빌 공급정보' }).querySelector('header')).toHaveTextContent('모집 합 170')
  openDetail('26A')
  for (const button of screen.queryAllByRole('button', { name: /^같음·해당 없음 \d+개 보기$/ })) fireEvent.click(button)
  expect(within(screen.getByRole('region', { name: '주택형 1 값' })).getByRole('group', { name: '주택형 1 모집수 반영 방법' })).toBeVisible()
})

it('함께 쓰는 수를 읽지 못한 주택형은 자기 모집수가 있어도 함께 쓰는 수 칸을 비워 보이고 단지 합을 미확인으로 보인다', () => {
  renderSupply(scenario('hansville'), review => {
    Object.assign(review.rows[0].cells.find(cell => cell.field === 'count')!, { before: 12, selected: false })
    for (const entry of review.shared) Object.assign(entry.cell, { before: null, value: null })
  })
  const shared = screen.getByRole('textbox', { name: '26A 함께 쓰는 모집 수' })
  expect(shared).toHaveValue('')
  expect(screen.getByRole('region', { name: '익산한스빌 공급정보' }).querySelector('header')).toHaveTextContent('모집 합 미확인')
})

it('한 공급대상의 이름 확인은 그 대상을 처음 쓰는 칸 하나만 주황색으로 묻고, 그 칸에서 답하면 대상을 쓰는 모든 줄에 함께 적용된다', () => {
  const found = scenario('hansville', undefined, hansvilleLinked)
  found.review.labels[0].cells = found.review.labels[0].cells.map(cell => cell.field === 'label' ? { ...cell, value: '청년', before: '기존 이름', selected: false, mode: 'keep', reviewed: false, state: 'confirm', extracted: { ...cell.extracted, value: '청년', state: 'confirm' } } : cell)
  const { latest, saved } = renderSupply(found)
  const names = screen.getAllByRole('textbox', { name: /공급대상 1 이름$/ })
  expect(names.length).toBeGreaterThan(1)
  expect(names.map(name => name.hasAttribute('data-pending'))).toEqual([true, ...names.slice(1).map(() => false)])
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:')).map(item => item.id)).toEqual(['target:0:0'])
  fireEvent.focus(names[0])
  fireEvent.click(screen.getByRole('button', { name: '공고문 값 청년 · 권장' }))
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:'))).toEqual([])
  expect(screen.getAllByRole('textbox', { name: /공급대상 1 이름$/ }).map(name => (name as HTMLInputElement).value)).toEqual(names.map(() => '청년'))
  expect(saved().targets.map(target => target.label)).toContain('청년')
})

it('다른 주택형을 펼쳐도 대상은 자동 선택되지 않고, 모집 수가 비어 있으면 0으로 표시하지 않는다', () => {
  const { changed } = renderSupply(scenario('gwangju', undefined, undefined, gwangjuLinked()))
  const table = within(screen.getByRole('region', { name: '첨단H-2BL 공급정보' }))
  const open = () => fireEvent.click(table.getByRole('button', { name: '대상 3개 합계. 모집 대상 묶기' }))
  open()
  const picker = screen.getByRole('dialog', { name: '모집 대상 묶기' })
  const more = within(picker).getByRole('combobox', { name: '다른 주택형 추가' })
  fireEvent.change(more, { target: { value: within(more).getByRole('option', { name: /36/ }).getAttribute('value') } })
  const added = within(picker).getByRole('group', { name: /36/ })
  expect(within(added).getAllByRole('checkbox')[0]).toHaveFocus()
  expect(within(picker).getAllByRole('checkbox', { checked: true })).toHaveLength(3)
  expect(picker).toHaveTextContent('합계 30세대')
  expect(changed).not.toHaveBeenCalled()
  fireEvent.click(within(picker).getByRole('button', { name: '닫기' }))
  fireEvent.change(table.getByRole('textbox', { name: '16(대학생,청년) 함께 쓰는 모집 수' }), { target: { value: '' } })
  open()
  expect(screen.getByRole('dialog', { name: '모집 대상 묶기' })).toHaveTextContent('수량 미입력')
})

it('함께 쓰는 칸 창에서 한 주택형을 빼면 그 주택형은 수가 빈 칸으로 따로 서서 확인할 것이 되고, 도로 넣으면 공고문에서 읽은 묶음으로 저장한다', () => {
  const { latest, saved } = renderSupply(scenario('hansville', undefined, hansvilleLinked))
  const original = saved().quotas
  fireEvent.click(screen.getByRole('button', { name: '26A·26B 함께. 모집 대상 묶기' }))
  const dialog = screen.getByRole('dialog', { name: '모집 대상 묶기' })
  expect(dialog).toHaveTextContent('대상 2개 선택')
  expect(dialog).toHaveTextContent('합계 170세대')
  fireEvent.click(within(within(dialog).getByRole('group', { name: '26B' })).getByRole('checkbox'))
  const updated = screen.getByRole('dialog', { name: '모집 대상 묶기' })
  expect(updated).toHaveTextContent('대상 1개 선택')
  expect(updated).toHaveTextContent('합계 170세대')
  expect(within(within(updated).getByRole('group', { name: '26A' })).getByRole('checkbox')).toBeDisabled()
  const own = screen.getByRole('textbox', { name: /^26B .*모집 수$/ })
  expect(own).toHaveValue('')
  expect(own).toHaveAttribute('data-pending', 'true')
  expect(pendingItems(latest()).some(item => item.id.startsWith('target:1:'))).toBe(true)
  fireEvent.click(within(within(updated).getByRole('group', { name: '26B' })).getByRole('checkbox'))
  expect(latest().regrouped).toEqual([])
  expect(saved().quotas).toEqual(original)
})

it('금액 칸을 고치면 그 줄만 바뀌고, 저장할 때 같은 임대조건으로 읽은 줄과 금액이 갈라지면 임대조건을 나눈다', () => {
  // 공고문이 26A·26B에 임대조건을 한 번 적은 경우로 바꾼다.
  const extraction = structuredClone(fixtures.hansville.extraction), sheet = extraction.data.supplySheet
  sheet.leaseTerms = [{ ...sheet.leaseTerms[0], members: sheet.leaseTerms.flatMap(term => term.members) }]
  sheet.evidence = sheet.evidence.filter(item => !item.path.startsWith('leaseTerms[1]'))
  const found = scenario('hansville', extraction, hansvilleLinked), term = found.review.extraction.sheet.leaseTerms[0]
  const { saved } = renderSupply(found)
  const shown = (value: unknown) => Number(value).toLocaleString('ko-KR')
  const before = screen.getAllByDisplayValue(shown(term.rentalDeposit))
  fireEvent.focus(before[0])
  fireEvent.change(before[0], { target: { value: '41900000' } })
  fireEvent.blur(before[0])
  // 금액은 공급대상마다 따로 본다. 같은 임대조건으로 읽은 26B 줄은 그대로다.
  expect(screen.getAllByDisplayValue('41,900,000')).toHaveLength(1)
  expect(screen.queryAllByDisplayValue(shown(term.rentalDeposit))).toHaveLength(before.length - 1)
  expect(saved().leaseTerms).toMatchObject([{ rentalDeposit: '41900000', members: ['cell:1'] }, { rentalDeposit: String(term.rentalDeposit), members: ['cell:2'] }])
})

it('같은 임대조건 칸의 지금 값이 서로 다르면 칸마다 주황색으로 묻고, 고른 값을 칸마다 저장한다', () => {
  // 공고문은 26A·26B 보증금을 한 번 적었고, 지금 공급표에는 관리자가 두 칸을 서로 다르게 고쳐 두었다(기본은 지금 값 유지).
  const extraction = structuredClone(fixtures.hansville.extraction), sheet = extraction.data.supplySheet
  sheet.leaseTerms = [{ ...sheet.leaseTerms[0], members: sheet.leaseTerms.flatMap(term => term.members) }]
  sheet.evidence = sheet.evidence.filter(item => !item.path.startsWith('leaseTerms[1]'))
  const found = scenario('hansville', extraction, hansvilleLinked), deposit = String(found.review.extraction.sheet.leaseTerms[0].rentalDeposit)
  const { latest, saved } = renderSupply(found, review => review.rows.forEach((row, at) => row.targets.forEach(target => {
    target.cells = target.cells.map(cell => cell.field === 'rentalDeposit' ? { ...cell, before: String(41000000 + at * 1000000), selected: false, mode: 'keep', reviewed: false, state: 'confirm', extracted: { ...cell.extracted, state: 'confirm' } } : cell)
  })))
  const first = screen.getByDisplayValue('41,000,000'), second = screen.getByDisplayValue('42,000,000')
  expect([first.hasAttribute('data-pending'), second.hasAttribute('data-pending')]).toEqual([true, true])
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:')).map(item => item.id)).toEqual(['target:0:0', 'target:1:0'])
  fireEvent.focus(first)
  fireEvent.blur(first)
  fireEvent.click(within(screen.getByRole('note')).getByRole('button', { name: /^공고문 값/ }))
  fireEvent.focus(second)
  fireEvent.blur(second)
  fireEvent.click(within(screen.getByRole('note')).getByRole('button', { name: /^지금 값/ }))
  expect(screen.getAllByDisplayValue(Number(deposit).toLocaleString('ko-KR'))).toHaveLength(1)
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:'))).toEqual([])
  expect(saved().leaseTerms).toMatchObject([{ rentalDeposit: deposit, members: ['cell:1'] }, { rentalDeposit: '42000000', members: ['cell:2'] }])
})

it('같은 임대조건 칸의 공고문 값과 지금 값이 모두 같으면 처음 칸 하나만 주황색으로 묻고, 그 답을 함께 써 임대조건 하나로 저장한다', () => {
  const extraction = structuredClone(fixtures.hansville.extraction), sheet = extraction.data.supplySheet
  sheet.leaseTerms = [{ ...sheet.leaseTerms[0], members: sheet.leaseTerms.flatMap(term => term.members) }]
  sheet.evidence = sheet.evidence.filter(item => !item.path.startsWith('leaseTerms[1]'))
  const found = scenario('hansville', extraction, hansvilleLinked)
  const { latest, saved } = renderSupply(found, review => review.rows.forEach(row => row.targets.forEach(target => {
    target.cells = target.cells.map(cell => cell.field === 'rentalDeposit' ? { ...cell, before: '41000000', selected: false, mode: 'keep', reviewed: false, state: 'confirm', extracted: { ...cell.extracted, state: 'confirm' } } : cell)
  })))
  const [first, second] = screen.getAllByDisplayValue('41,000,000')
  expect([first.hasAttribute('data-pending'), second.hasAttribute('data-pending')]).toEqual([true, false])
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:')).map(item => item.id)).toEqual(['target:0:0'])
  fireEvent.focus(first)
  fireEvent.blur(first)
  const note = screen.getByRole('note')
  expect(note).toHaveTextContent('에도 이 답(공고문 값·지금 값)이 함께 적용됩니다')
  fireEvent.click(within(note).getByRole('button', { name: /^지금 값/ }))
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:'))).toEqual([])
  expect(saved().leaseTerms).toMatchObject([{ rentalDeposit: '41000000', members: ['cell:1', 'cell:2'] }])
})

it('줄이 많아 접혀 있는 주택형의 칸으로 옮기라는 요청이 오면 그 주택형의 대상별 줄을 펼쳐 그 칸을 보인다', () => {
  // 단지를 정한 주택형만 접힌다. 광주 공고문 단지는 서버 단지 찾기가 주소로 지금 단지에 이었다.
  const { review, workspace, housing } = scenario('gwangju', undefined, undefined, gwangjuLinked())
  const props = { review, workspace, housing, complexes: {}, filter: 'all' as ReviewFilter, empty: '', onChange: () => {}, onEvidence: () => {} }
  const { rerender } = render(<MemoryRouter><ReviewSupply {...props} /></MemoryRouter>)
  const closed = [...document.querySelectorAll('th[data-review-id^="row:"]')].find(header => header.querySelector('button[aria-label$="대상별 줄 펼치기"]'))!
  const row = closed.getAttribute('data-review-id')!.slice(4), toggle = () => document.querySelector(`th[data-review-id="row:${row}"] button[aria-label*="대상별 줄"]`)
  expect(document.querySelector(`[data-review-id="target:${row}:1"]`)).toBeNull()
  rerender(<MemoryRouter><ReviewSupply {...props} jump={{ id: `target:${row}:1`, nonce: 1 }} /></MemoryRouter>)
  expect(toggle()).toHaveAttribute('aria-expanded', 'true')
  expect(document.querySelector(`[data-review-id="target:${row}:1"]`)).not.toBeNull()
})

it('신청 조건 확인도 그 대상을 처음 쓰는 줄의 분류 칩에서만 묻고, 창에서 공고문 조건을 쓰면 대상을 쓰는 모든 줄의 확인이 풀린다', () => {
  const found = scenario('hansville', undefined, hansvilleLinked)
  found.review.labels[0].cells = found.review.labels[0].cells.map(cell => cell.field === 'applicationCondition' ? { ...cell, value: '무주택 세대구성원', before: '기존 조건', selected: false, mode: 'keep', reviewed: false, state: 'confirm', extracted: { ...cell.extracted, value: '무주택 세대구성원', state: 'confirm' } } : cell)
  const { latest } = renderSupply(found)
  const chips = screen.getAllByRole('button', { name: /분류·신청 조건 고치기$/ }).filter(chip => chip.closest('td')?.getAttribute('data-review-id')?.endsWith(':0'))
  expect(chips.length).toBeGreaterThan(1)
  expect(chips.map(chip => chip.hasAttribute('data-pending'))).toEqual([true, ...chips.slice(1).map(() => false)])
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:')).map(item => item.id)).toEqual(['target:0:0'])
  fireEvent.click(chips[0])
  // 답할 질문은 분류 칩보다 앞에 있어 창을 열자마자 보인다.
  const dialog = screen.getByRole('dialog'), ask = within(dialog).getByRole('group', { name: '신청 조건 값 고르기' })
  expect(ask.compareDocumentPosition(within(dialog).getByRole('group', { name: '분류' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: '공고문 조건 쓰기 · 권장' }))
  expect(pendingItems(latest()).filter(item => item.id.startsWith('target:'))).toEqual([])
  expect(screen.getAllByRole('button', { name: /분류·신청 조건 고치기$/ }).some(chip => chip.hasAttribute('data-pending'))).toBe(false)
})

it('분류·신청 조건 창을 Esc로 닫으면 창이 사라지고 창을 연 분류 칩으로 초점이 돌아온다', () => {
  renderSupply(scenario('hansville'))
  // 이름 칸을 먼저 골라 그 칸의 창이 열린 뒤에 분류 창을 열어도 초점은 분류 칩으로 돌아와야 한다.
  const name = screen.getAllByRole('textbox', { name: /공급대상 1 이름$/ })[0]
  name.focus(); fireEvent.focus(name)
  const chip = screen.getAllByRole('button', { name: '일반 분류·신청 조건 고치기' })[0]
  chip.focus()
  fireEvent.click(chip)
  const dialog = screen.getByRole('dialog', { name: '일반 분류·신청 조건' })
  within(dialog).getByRole('button', { name: '청년' }).focus()
  fireEvent.keyDown(document.activeElement!, { key: 'Escape' })
  expect(screen.queryByRole('dialog', { name: '일반 분류·신청 조건' })).not.toBeInTheDocument()
  expect(chip).toHaveFocus()
})

it('공급대상이 하나인 주택형은 관리자가 고친 모집수를 표의 모집 칸 하나에서만 묻고, 거기서 고른 값으로 저장한다', () => {
  // 공고문은 주택형마다 공급대상 하나의 모집 수를 적었고(주택형 모집수 = 그 대상만의 수), 지금 공급표는 첫 주택형 모집 수를 관리자가 2 늘려 두었다.
  const response = sheetResponse('익산한스빌', [{ name: '051.9800A', area: 51.98, count: 10 }, { name: '059.9100A', area: 59.91, count: 6 }])
  const found = scenario('hansville', response, extracted => {
    const sheet = hansvilleLinked(extracted), first = sheet.cells.find(cell => cell.housingType === sheet.housingTypes[0].key)!.key
    return { ...sheet, quotas: sheet.quotas.map(quota => quota.kind === 'WINNER' && quota.members.length === 1 && quota.members[0] === first ? { ...quota, count: 12, adminModified: true } : quota) }
  })
  const pdfCount = 10
  const { latest, saved } = renderSupply(found)
  expect(pendingItems(latest()).map(item => item.id).filter(id => id.startsWith('cell:housingTypes[0]') || id.startsWith('target:0:'))).toEqual(['target:0:0'])
  const input = screen.getAllByRole('textbox', { name: /모집 수$/ }).find(item => item.hasAttribute('data-pending'))!
  fireEvent.focus(input)
  fireEvent.click(within(screen.getByRole('note')).getByRole('button', { name: /^공고문 값 .* · 권장$/ }))
  expect(pendingItems(latest()).filter(item => item.id.startsWith('cell:housingTypes[0]') || item.id.startsWith('target:0:'))).toEqual([])
  const firstType = saved().housingTypes[0].key, firstCell = saved().cells.find(cell => cell.housingType === firstType)!.key
  expect(saved().quotas.find(quota => quota.kind === 'WINNER' && quota.members.length === 1 && quota.members[0] === firstCell)?.count).toBe(pdfCount)
  // 주택형 값 창에는 같은 수를 다시 묻는 주택형 모집수 칸이 없다.
  openDetail(found.review.extraction.sheet.housingTypes[0].name ?? '')
  expect(screen.queryByRole('textbox', { name: /모집수 수정$/ })).not.toBeInTheDocument()
})

it('주택형 수정은 취소하면 버리고 저장할 때만 표와 공급표에 함께 반영한다', () => {
  const { changed, saved } = renderSupply(scenario('hansville', undefined, hansvilleLinked))
  openDetail('26A')
  const edit = () => {
    const panel = within(screen.getByRole('region', { name: '주택형 1 값' }))
    fireEvent.click(panel.getByRole('button', { name: '26A 주택형명 수정' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(panel.getByLabelText('주택형명')).toHaveFocus()
    return panel
  }
  const first = edit()
  fireEvent.change(first.getByLabelText('주택형명'), { target: { value: '잘못된 이름' } })
  fireEvent.click(first.getByRole('button', { name: '취소' }))
  expect(changed).not.toHaveBeenCalled()
  const form = edit()
  const name = form.getByLabelText('주택형명')
  expect(name).toHaveValue('26A')
  fireEvent.change(name, { target: { value: ' ' } })
  expect(form.getByRole('button', { name: '저장' })).toBeDisabled()
  fireEvent.change(name, { target: { value: '26C' } })
  fireEvent.change(form.getByLabelText(/전용면적/), { target: { value: '26.51' } })
  fireEvent.change(form.getByRole('combobox', { name: '연결 주택타입' }), { target: { value: '10353' } })
  fireEvent.click(form.getByRole('button', { name: '저장' }))
  expect(screen.queryByRole('region', { name: '주택형 1 값' })).not.toBeInTheDocument()
  expect(headerOf('26C')).toHaveTextContent('전용 26.51㎡')
  expect(saved().housingTypes[0]).toMatchObject({ name: '26C', exclusiveArea: 26.51, housingTypeId: 10353 })
})

it('관리 메뉴의 주택형 삭제은 확인 창에서 삭제를 눌러야 그 주택형을 표에서 빼고 저장하지 않으며, 표 아래 되돌리기로 돌아온다', async () => {
  const { review, workspace, housing } = daegu()
  const { saved } = renderSupply({ review, workspace, housing, extraction: review.extraction })
  const names = () => screen.getAllByRole('rowheader').map(header => header.querySelector('strong')?.textContent)
  const before = names(), first = before[0]!
  fireEvent.click(screen.getByRole('button', { name: `${first} 관리` }))
  fireEvent.click(screen.getByRole('button', { name: `${first} 삭제` }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: '취소' }))
  await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
  expect(names()).toEqual(before)
  fireEvent.click(screen.getByRole('button', { name: `${first} 관리` }))
  fireEvent.click(screen.getByRole('button', { name: `${first} 삭제` }))
  const dialog = await screen.findByRole('dialog')
  expect(dialog).toHaveTextContent(`${first}을(를) 삭제할까요?`)
  fireEvent.click(within(dialog).getByRole('button', { name: '삭제' }))
  await waitFor(() => expect(names()).toEqual(before.slice(1)))
  expect(screen.getByRole('list', { name: /삭제한 주택형$/ })).toHaveTextContent(first)
  expect(saved().housingTypes.map(type => type.name)).not.toContain(first)
  fireEvent.click(screen.getByRole('button', { name: `${first} 되돌리기` }))
  expect(names()).toEqual(before)
})

it('단지 정하기의 단지 삭제는 확인 뒤 그 단지 표를 없애고 그 줄에 되돌리기만 남기며, 되돌리면 표가 돌아온다', async () => {
  const { review, workspace, housing } = daegu()
  const { saved } = renderSupply({ review, workspace, housing, extraction: review.extraction })
  const section = screen.getAllByRole('region').find(region => /공급정보$/.test(region.getAttribute('aria-label') ?? '') && region.getAttribute('aria-label') !== '공급정보 안내')!
  const name = section.getAttribute('aria-label')!, complex = name.replace(/ 공급정보$/, '')
  const decisions = within(screen.getByRole('region', { name: 'PDF 단지 정하기' }))
  fireEvent.click(decisions.getByRole('button', { name: `${complex} 단지 삭제` }))
  fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: '삭제' }))
  await waitFor(() => expect(screen.queryByRole('region', { name })).not.toBeInTheDocument())
  const line = decisions.getByRole('group', { name: `PDF 단지 ${complex}` })
  expect(line).toHaveTextContent('삭제함')
  expect(saved().housingTypes.filter(type => type.complexName === complex)).toEqual([])
  fireEvent.click(within(line).getByRole('button', { name: /되돌리기/ }))
  expect(within(screen.getByRole('region', { name })).getByRole('table')).toBeInTheDocument()
})

it('주택형 추가로 공고문에 없는 주택형 줄을 더하고, 단지 추가로 새 단지 표를 만들어 단지 정하기에 올린다', async () => {
  const found = daegu(), { workspace, housing } = found
  const review = { ...found.review, extraction: { ...found.review.extraction, complexes: [...found.review.extraction.complexes,
    { name: '개요에만 있는 단지', address: null, totalHouseholdCount: null, parkingCount: null }] } }
  const { latest, moved } = renderSupply({ review, workspace, housing, extraction: review.extraction })
  fireEvent.click(screen.getAllByRole('button', { name: '주택형 추가' })[0])
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  expect(form.getByRole('alert')).toHaveTextContent('주택형 이름을 적으세요.')
  fireEvent.change(form.getByRole('textbox', { name: '주택형 이름' }), { target: { value: '59A' } })
  fireEvent.change(form.getByRole('textbox', { name: '전용면적 (㎡)' }), { target: { value: '59.9' } })
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  expect(headerOf('59A')).toHaveTextContent('전용 59.9㎡')
  // 새 줄은 표 맨 아래에 붙으므로 그 줄로 옮긴다. 공고문 값도 지금 값도 없는 칸에는 고를 값을 묻지 않는다.
  expect(moved).toHaveBeenLastCalledWith(`target:${latest().rows.length - 1}:0`)
  fireEvent.focus(screen.getAllByRole('textbox', { name: /^59A .* 보증금$/ })[0])
  expect(screen.queryByRole('note')).not.toBeInTheDocument()
  expect(latest().rows.at(-1)?.cells.find(cell => cell.field === 'name')?.value).toBe('59A')

  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const complex = within(screen.getByRole('group', { name: '단지 추가' }))
  // 공고문 단지 개요 가운데 공급표에 없는 단지 이름을 후보로 보이고, 누르면 단지 이름에 채운다.
  const suggestions = within(complex.getByRole('group', { name: '공고문 단지 이름 후보' }))
  expect(suggestions.getAllByRole('button').map(button => button.textContent)).toEqual(['개요에만 있는 단지'])
  fireEvent.click(suggestions.getByRole('button', { name: '개요에만 있는 단지' }))
  expect(complex.getByRole('textbox', { name: '단지 이름' })).toHaveValue('개요에만 있는 단지')
  fireEvent.change(complex.getByRole('textbox', { name: '단지 이름' }), { target: { value: '새 행복주택' } })
  fireEvent.change(complex.getByRole('textbox', { name: '주택형 이름' }), { target: { value: '46A' } })
  // 공급대상은 여러 개 고를 수 있다. 처음 골라 둔 대상을 빼고 직접 입력만 고른다.
  const targets = within(complex.getByRole('group', { name: '공급대상' }))
  targets.getAllByRole('checkbox', { checked: true }).forEach(box => fireEvent.click(box))
  fireEvent.click(targets.getByRole('checkbox', { name: '직접 입력' }))
  fireEvent.change(complex.getByRole('textbox', { name: '새 공급대상 이름' }), { target: { value: '일반' } })
  await waitFor(() => expect(complex.getByRole('button', { name: '단지 추가' })).toBeEnabled())
  fireEvent.click(complex.getByRole('button', { name: '단지 추가' }))
  expect(within(screen.getByRole('region', { name: '새 행복주택 공급정보' })).getByRole('table')).toBeInTheDocument()
  expect(within(screen.getByRole('region', { name: 'PDF 단지 정하기' })).getByRole('group', { name: 'PDF 단지 새 행복주택' })).toBeInTheDocument()
})

it('단지 추가에서 공급표에 빠진 지금 공급정보 주택형을 여럿 고르면 지우지 않고 그 주택형과 단지 연결을 이어 새 단지로 더한다', () => {
  const found = daegu(), { review } = found
  const base = found.workspace.supply.sheet.housingTypes[0]
  const missing = ['36A', '46A'].map((name, at) => ({ ...base, key: `row:${9000 + at}`, id: 9000 + at, announcementComplexId: null, complexName: '양산물금2 H-1BL',
    housingComplexId: 900, housingComplexName: '양산물금2 H-1BL', housingTypeId: null, name, exclusiveArea: 36 + at * 10, displayOrder: 100 + at }))
  const workspace = { ...found.workspace, supply: { ...found.workspace.supply, sheet: { ...found.workspace.supply.sheet, housingTypes: [...found.workspace.supply.sheet.housingTypes, ...missing] } } }
  const { latest, saved } = renderSupply({ ...found, workspace })
  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  const existing = within(form.getByRole('group', { name: '지금 공급정보의 주택형에 잇기' }))
  fireEvent.click(existing.getByRole('checkbox', { name: '양산물금2 H-1BL · 36A · 전용 36㎡' }))
  fireEvent.click(existing.getByRole('checkbox', { name: '양산물금2 H-1BL · 46A · 전용 46㎡' }))
  // 고른 주택형의 이름·면적을 쓰므로 이름 칸을 묻지 않는다.
  expect(form.queryByRole('textbox', { name: '주택형 이름' })).not.toBeInTheDocument()
  fireEvent.click(form.getByRole('button', { name: '주택형 2개 추가' }))
  expect(latest().rows.slice(-2).map(row => row.existing?.key)).toEqual(['row:9000', 'row:9001'])
  expect(within(screen.getByRole('region', { name: '양산물금2 H-1BL 공급정보' })).getByRole('table')).toBeInTheDocument()
  const types = saved().housingTypes.filter(type => type.housingComplexId === 900)
  expect(types.map(type => [type.key, type.name])).toEqual([['row:9000', '36A'], ['row:9001', '46A']])
  expect(latest().rows.length).toBe(review.rows.length + 2)
})

it('지금 공급대상이 있는 주택형을 이으면 공급대상을 다시 묻지 않고 지금 대상과 금액을 그대로 가져온다', () => {
  const found = daegu(), current = found.workspace.supply.sheet
  const type = { ...current.housingTypes[0], key: 'row:9000', id: 9000, announcementComplexId: null, complexName: '양산물금2 H-1BL', housingComplexId: 900, housingComplexName: '양산물금2 H-1BL', housingTypeId: null, name: '36A', exclusiveArea: 36, displayOrder: 100 }
  const sheet = { ...current, housingTypes: [...current.housingTypes, type], targets: [...current.targets, { key: 'target:9000', id: 9000, label: '신혼부부·한부모가족', applicationCondition: '', groups: [], displayOrder: 100 }],
    cells: [...current.cells, { key: 'cell:9000', id: 9000, housingType: 'row:9000', target: 'target:9000', displayOrder: 0 }],
    leaseTerms: [...current.leaseTerms, { key: 'lease:9000', id: 9000, rentalDeposit: '59200000', monthlyRent: '298960', convertedDeposit: '35000000', members: ['cell:9000'], adminModified: false }] }
  const { saved } = renderSupply({ ...found, workspace: { ...found.workspace, supply: { ...found.workspace.supply, sheet } } })
  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  expect(form.getByRole('group', { name: '공급대상' })).toBeInTheDocument()
  fireEvent.click(form.getByRole('checkbox', { name: '양산물금2 H-1BL · 36A · 전용 36㎡' }))
  expect(form.queryByRole('group', { name: '공급대상' })).not.toBeInTheDocument()
  fireEvent.click(form.getByRole('button', { name: '주택형 1개 추가' }))
  expect(saved().cells.filter(cell => cell.housingType === 'row:9000').map(cell => cell.key)).toEqual(['cell:9000'])
  expect(saved().leaseTerms.find(lease => lease.members.includes('cell:9000'))).toMatchObject({ rentalDeposit: '59200000', monthlyRent: '298960', convertedDeposit: '35000000' })
})

it('단지 추가 중 공고문 이름으로 후보를 비교하고 고른 단지에 새 주택형을 연결한다', async ({ onTestFinished }) => {
  onTestFinished(() => { vi.restoreAllMocks() })
  const api = await import('../management/api')
  const matching = await import('../ingest/supplyMatchingApi')
  const found = daegu()
  const name = '양산사송 H-1BL'
  found.review.extraction = { ...found.review.extraction, complexes: [{ name, address: null, totalHouseholdCount: null, parkingCount: null }] }
  const resolve = vi.spyOn(api, 'requestManagementApi').mockResolvedValue({ missingFromSheet: [], complexes: [{
    sheetName: name, name, address: null, totalHouseholdCount: null, agencyComplex: null, outcome: 'CHOOSE', reason: null,
    housingComplexId: null, housingComplexName: null, candidates: ['양산물금', '양산사송 LH 1단지'].map((label, i) => ({
      housingComplexId: 41 + i, name: label, roadAddress: '경상남도 양산시', supplyType: 'HAPPY_HOUSING', totalHouseholdCount: 200, renamable: true, sameName: false })),
  }] })
  vi.spyOn(api, 'getManagementPage').mockResolvedValue({ items: [], page: 0, totalPages: 0, totalElements: 0, hasNext: false })
  vi.spyOn(api, 'getManagementDetail').mockResolvedValue({ ...found.workspace.detail, data: { address: { pnu: '123' } } })
  vi.spyOn(matching, 'getMatchingHousingTypes').mockResolvedValue([{ id: 55, name: '46A', exclusiveArea: 46, supplyArea: null }])
  const { latest, changed } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  fireEvent.click(form.getByRole('button', { name: '단지 추가' }))
  fireEvent.click(form.getByRole('button', { name }))
  expect(form.queryByText('단지 이름을 적으세요.')).toBeNull()
  // 등록된 단지를 찾는 동안에는 연결 없이 더하지 못한다.
  expect(form.getByRole('button', { name: '단지 추가' })).toBeDisabled()
  const candidates = await form.findByRole('group', { name: '단지 찾기 후보' })
  expect(resolve.mock.calls[0][2]).toMatchObject({ sheetComplexNames: expect.arrayContaining([name]) })
  fireEvent.click(await form.findByRole('button', { name: '단지 검색' }))
  await form.findByRole('button', { name: '단지 검색' })
  expect(form.queryByText('일치하는 단지가 없습니다.')).toBeNull()
  expect(candidates).toHaveTextContent('양산사송 LH 1단지 · 경상남도 양산시 · 행복주택 · 200세대')
  fireEvent.click(within(candidates).getByRole('button', { name: '양산사송 LH 1단지에 연결' }))
  expect(await form.findByText(/양산사송 LH 1단지에 연결됨/)).toBeVisible()
  expect(changed).not.toHaveBeenCalled()
  fireEvent.change(form.getByLabelText('단지 이름'), { target: { value: '다른 이름' } })
  expect(form.queryByText(/양산사송 LH 1단지에 연결됨/)).toBeNull()
  fireEvent.click(form.getByRole('button', { name }))
  fireEvent.click(await form.findByRole('button', { name: '양산사송 LH 1단지에 연결' }))
  await form.findByText(/양산사송 LH 1단지에 연결됨/)
  // 연결한 단지의 주택타입을 고르면 이름·면적을 적지 않고 그 주택타입에 잇는다.
  fireEvent.click(form.getByRole('checkbox', { name: /^46A · 전용 46㎡/ }))
  expect(form.queryByLabelText('주택형 이름')).toBeNull()
  fireEvent.click(form.getByRole('button', { name: '단지 추가' }))
  expect(latest().complexes[name]).toMatchObject({ housingComplexId: 42, supplyPnu: '123', chosen: true })
  expect(latest().rows.at(-1)?.candidates[0].id).toBe(55)
  expect(latest().rows.at(-1)?.cells.find(cell => cell.field === 'name')?.value).toBe('46A')
  expect(latest().rows.at(-1)?.cells.find(cell => cell.field === 'housingTypeId')?.value).toBe(55)
})

it('추가할 단지의 주소 조회가 실패해도 이름으로 검색하고 취소하면 공급표는 그대로다', async ({ onTestFinished }) => {
  const api = await import('../management/api')
  onTestFinished(() => { vi.restoreAllMocks() })
  vi.spyOn(api, 'requestManagementApi').mockRejectedValue(new Error('조회 실패'))
  const found = daegu()
  const search = vi.spyOn(api, 'getManagementPage').mockResolvedValue({
    items: [{ ...found.workspace.detail.summary, name: '양산사송 1단지' }], page: 0, totalPages: 1, totalElements: 1, hasNext: false,
  })
  const { changed } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  fireEvent.change(form.getByLabelText('단지 이름'), { target: { value: '양산사송' } })
  expect(await form.findByText('양산사송 1단지')).toBeVisible()
  expect(search.mock.calls[0][1].get('rental')).toBe('NATIONAL_RENTAL')
  fireEvent.click(form.getByRole('button', { name: '취소' }))
  expect(changed).not.toHaveBeenCalled()
})

it('새 단지를 등록한 뒤 상세 조회만 실패하면 다시 등록하지 않고 같은 단지에 연결을 재시도한다', async ({ onTestFinished }) => {
  const api = await import('../management/api')
  const matching = await import('../ingest/supplyMatchingApi')
  const registration = await import('./NewComplexRegistration')
  onTestFinished(() => { vi.restoreAllMocks() })
  const found = daegu()
  vi.spyOn(api, 'requestManagementApi').mockResolvedValue({ missingFromSheet: [], complexes: [] })
  vi.spyOn(api, 'getManagementPage').mockResolvedValue({ items: [], page: 0, totalPages: 0, totalElements: 0, hasNext: false })
  vi.spyOn(registration, 'NewComplexRegistration').mockImplementation(({ onCreated }) =>
    <button onClick={() => onCreated({ id: 88, name: '새 행복주택' })}>단지 등록하고 연결</button>)
  vi.spyOn(api, 'getManagementDetail').mockRejectedValueOnce(new Error('상세 조회 실패')).mockResolvedValue(found.workspace.detail)
  vi.spyOn(matching, 'getMatchingHousingTypes').mockResolvedValue([])
  const { latest } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '단지 추가' }))
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  fireEvent.change(form.getByLabelText('단지 이름'), { target: { value: '새 단지' } })
  await form.findByRole('button', { name: '단지 등록하고 연결' })
  fireEvent.click(form.getByRole('button', { name: '기존 단지 검색' }))
  expect(form.getByText('일치하는 단지가 없습니다.')).toBeVisible()
  fireEvent.click(form.getByRole('button', { name: '새 단지 등록' }))
  fireEvent.click(form.getByRole('button', { name: '단지 등록하고 연결' }))
  expect(await form.findByText('상세 조회 실패')).toBeVisible()
  expect(form.queryByRole('button', { name: '단지 등록하고 연결' })).toBeNull()
  fireEvent.click(form.getByRole('button', { name: '연결 다시 시도' }))
  await form.findByText('새 행복주택에 연결됨')
  fireEvent.change(form.getByLabelText('주택형 이름'), { target: { value: '46A' } })
  fireEvent.click(form.getByRole('button', { name: '단지 추가' }))
  expect(latest().complexes['새 단지']).toMatchObject({ housingComplexId: 88, category: 'NEW_SUPPLY' })
})

/** 구미인의 39형(39.64㎡) 한 줄을 단지 77에 정했다. 단지에는 이름이 같은 39형 주택타입이 둘(39.64㎡·39.94㎡) 있다. */
function oneType() {
  const response = sheetResponse('구미인의', [{ name: '39', area: 39.64, count: 50 }])
  response.data.supplySheet.quotas = []
  response.data.supplySheet.evidence = response.data.supplySheet.evidence.filter(item => !item.path.startsWith('quotas'))
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '구미인의', { ...found.review.complexes['구미인의'], chosen: true, housingComplexId: 77 }, [
    { id: 1, name: '39', exclusiveArea: 39.64, supplyArea: null },
    { id: 2, name: '39', exclusiveArea: 39.94, supplyArea: null },
  ])
  return found
}

function twoTypes() {
  const found = oneType()
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.94, targets: [0] })
  return found
}

/** 저장할 공급표에서 이름이 name인 주택형과 그 칸의 공급대상 이름 */
function savedType(sheet: ReturnType<typeof assembledSheet>, name: string) {
  const types = sheet.housingTypes.filter(type => type.name === name)
  return types.map(type => sheet.cells.filter(cell => cell.housingType === type.key).map(cell => sheet.targets.find(target => target.key === cell.target)?.label))
}

it('같은 단지에 공급대상마다 한 줄씩 더한 같은 이름·면적의 주택형은 저장할 때 한 주택형의 대상별 칸으로 합친다', () => {
  const found = oneType()
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.64, targets: ['고령자'] })
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: null, targets: ['주거급여수급자'] })
  const { saved } = renderSupply(found)
  expect(savedType(saved(), '39')).toEqual([['일반', '고령자', '주거급여수급자']])
  // 표에는 줄을 그대로 두고, 저장할 때 합친다는 것을 그 줄에서 알린다.
  expect(screen.getAllByText('같은 이름 줄과 저장할 때 한 주택형으로 합칩니다')).toHaveLength(3)
})

it('합친 주택형의 칸은 각 줄에서 적은 모집 수·금액을 그대로 가진다', () => {
  const found = oneType()
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.64, targets: ['고령자'] })
  const added = found.review.rows[1].targets[0].cell
  found.review = setMoney(setOwnCount(found.review, added, 'WINNER', '7'), added, 'rentalDeposit', '19000000')
  const sheet = assembledSheet(found.review, found.workspace)
  const [type] = sheet.housingTypes.filter(item => item.name === '39')
  const cell = sheet.cells.find(item => item.housingType === type.key && sheet.targets.find(target => target.key === item.target)?.label === '고령자')!
  expect(sheet.quotas.filter(quota => quota.members.includes(cell.key)).map(quota => [quota.kind, quota.count])).toEqual([['WINNER', 7]])
  expect(sheet.leaseTerms.find(lease => lease.members.includes(cell.key))?.rentalDeposit).toBe('19000000')
})

it('면적을 모르는 줄은 먼저 맞는 같은 이름 줄과 합치고, 면적이 다른 같은 이름 줄은 따로 둔다', () => {
  const response = sheetResponse('구미인의', [{ name: '39', area: 39.64, count: 50 }])
  response.data.supplySheet.housingTypes[0].exclusiveArea = null as unknown as number
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '구미인의', { ...found.review.complexes['구미인의'], chosen: true, housingComplexId: 77 }, [])
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.64, targets: ['고령자'] })
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.94, targets: ['주거급여수급자'] })
  const sheet = assembledSheet(found.review, found.workspace)
  expect(sheet.housingTypes.filter(type => type.name === '39').map(type => type.exclusiveArea)).toEqual([39.64, 39.94])
  expect(savedType(sheet, '39')).toEqual([['일반', '고령자'], ['주거급여수급자']])
})

it('주택형 전체 모집수가 있는 줄에 공급대상을 더하면 그 수는 원래 대상들이 함께 쓰는 수로 남고 고칠 수 있다', () => {
  const response = sheetResponse('구미인의', [{ name: '39', area: 39.64, count: 20 }])
  const supply = response.data.supplySheet
  supply.targets.push({ key: 't1', label: '고령자', applicationCondition: null })
  supply.cells.push({ housingType: 'h0', target: 't1' })
  supply.evidence.push({ path: 'cells[1]', page: 3, quote: '39 고령자' }, { path: 'quotas[0].count', page: 3, quote: '39 20' })
  supply.quotas = [{ kind: 'WINNER', count: 20, members: [{ housingType: 'h0', target: 't0' }, { housingType: 'h0', target: 't1' }] }]
  supply.leaseTerms[0].members.push({ housingType: 'h0', target: 't1' })
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '구미인의', { ...found.review.complexes['구미인의'], chosen: true, housingComplexId: 77 }, [])
  const { saved } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '39 관리' }))
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  const pop = within(screen.getByRole('group', { name: '39 공급대상 추가' }))
  fireEvent.click(pop.getByRole('checkbox', { name: '주거급여수급자 (새 대상)' }))
  fireEvent.click(pop.getByRole('button', { name: '추가' }))
  const shared = screen.getByRole('textbox', { name: /함께 쓰는 모집 수/ })
  expect(shared).toHaveValue('20')
  fireEvent.change(shared, { target: { value: '25' } })
  const sheet = saved(), [type] = sheet.housingTypes
  const keyOf = (label: string) => sheet.cells.find(cell => cell.housingType === type.key && sheet.targets.find(target => target.key === cell.target)?.label === label)!.key
  expect(sheet.quotas.find(quota => quota.members.includes(keyOf('일반')))).toMatchObject({ count: 25, members: [keyOf('일반'), keyOf('고령자')] })
  expect(sheet.quotas.some(quota => quota.members.includes(keyOf('주거급여수급자')))).toBe(false)
})

it('공급대상을 더해도 그 줄에서 이미 고친 값은 그대로 저장한다', () => {
  const found = oneType()
  const row = found.review.rows[0]
  found.review = { ...found.review, rows: [{ ...row, cells: row.cells.map(cell => cell.field === 'expectedMoveInMonth' ? editCell(cell, '2027-03') : cell) }] }
  const { saved } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '39 관리' }))
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  fireEvent.click(within(screen.getByRole('group', { name: '39 공급대상 추가' })).getByRole('checkbox', { name: '고령자 (새 대상)' }))
  fireEvent.click(screen.getByRole('button', { name: '추가' }))
  expect(saved().housingTypes[0].expectedMoveInMonth).toBe('2027-03')
  expect(savedType(saved(), '39')).toEqual([['일반', '고령자']])
})

it('직접 입력한 이름이 이 공고의 기존 대상과 같으면 새 대상을 만들지 않고 그 대상을 쓴다', () => {
  const found = oneType()
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '46', exclusiveArea: 46.5, targets: ['일 반'] })
  const general = found.review.extraction.sheet.targets.findIndex(target => target.label === '일반')
  expect(found.review.extraction.sheet.targets.filter(target => target.label.replace(/\s+/g, '') === '일반')).toHaveLength(1)
  expect(found.review.rows.at(-1)!.targets.map(target => found.review.extraction.sheet.cells[target.cell].target)).toEqual([general])
  expect(savedType(assembledSheet(found.review, found.workspace), '46')).toEqual([['일반']])
})

it('공급대상 추가 창은 아무 대상도 미리 고르지 않고, 고르지 않고 추가하면 알린다', () => {
  renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '39 관리' }))
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  const pop = within(screen.getByRole('group', { name: '39 공급대상 추가' }))
  expect(pop.queryAllByRole('checkbox', { checked: true })).toHaveLength(0)
  fireEvent.click(pop.getByRole('button', { name: '추가' }))
  expect(pop.getByRole('alert')).toHaveTextContent('공급대상을 하나 이상 고르세요.')
})

it('같은 이름·면적의 두 줄에 같은 공급대상이 있으면 합치지 못하는 줄을 가리켜 고치게 한다', () => {
  const found = oneType()
  found.review = addHousingType(found.review, found.workspace, found.housing, { complexName: '구미인의', name: '39', exclusiveArea: 39.64, targets: [0] })
  expect(() => assembledSheet(found.review, found.workspace)).toThrow(/구미인의 39: 같은 이름의 주택형 줄에 같은 공급대상이 또 있습니다/)
})

it('주택형 관리에서 공급대상을 더하면 그 주택형에 대상별 줄이 생기고 한 주택형으로 저장한다', () => {
  const { saved } = renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '39 관리' }))
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  const pop = within(screen.getByRole('group', { name: '39 공급대상 추가' }))
  // 이 주택형에 이미 있는 '일반'은 고를 수 없다.
  expect(pop.queryByRole('checkbox', { name: '일반' })).toBeNull()
  fireEvent.click(pop.getByRole('checkbox', { name: '고령자 (새 대상)' }))
  fireEvent.click(pop.getByRole('checkbox', { name: '주거급여수급자 (새 대상)' }))
  fireEvent.click(pop.getByRole('button', { name: '추가' }))
  expect(savedType(saved(), '39')).toEqual([['일반', '고령자', '주거급여수급자']])
  expect(within(headerOf('39')).getByRole('button', { name: '39 대상별 줄 접기' })).toBeInTheDocument()
})

it('직접 적은 공급대상 이름이 분류 이름을 가운뎃점으로 이었으면 나눈 이름마다 분류를 둔다', () => {
  const { latest } = renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '39 관리' }))
  fireEvent.click(screen.getByRole('button', { name: '공급대상 추가' }))
  const pop = within(screen.getByRole('group', { name: '39 공급대상 추가' }))
  pop.queryAllByRole('checkbox', { checked: true }).forEach(box => fireEvent.click(box))
  fireEvent.click(pop.getByRole('checkbox', { name: '직접 입력' }))
  fireEvent.change(pop.getByRole('textbox', { name: '새 공급대상 이름' }), { target: { value: '신혼부부·한부모가족' } })
  fireEvent.click(pop.getByRole('button', { name: '추가' }))
  expect(latest().extraction.sheet.targets.at(-1)).toMatchObject({ label: '신혼부부·한부모가족', groups: ['NEWLYWED', 'SINGLE_PARENT'] })
})

it('주택형 추가에서 공급대상을 여럿 고르면 한 주택형에 대상마다 칸을 만든다', () => {
  const { saved } = renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '주택형 추가' }))
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  fireEvent.change(form.getByRole('textbox', { name: '주택형 이름' }), { target: { value: '59A' } })
  fireEvent.click(within(form.getByRole('group', { name: '공급대상' })).getByRole('checkbox', { name: '청년 (새 대상)' }))
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  expect(savedType(saved(), '59A')).toEqual([['일반', '청년']])
})

it('주택형 추가에서 공급대상을 모두 빼면 더하지 않고 고르라고 알린다', () => {
  const { latest } = renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '주택형 추가' }))
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  fireEvent.change(form.getByRole('textbox', { name: '주택형 이름' }), { target: { value: '59A' } })
  fireEvent.click(within(form.getByRole('group', { name: '공급대상' })).getByRole('checkbox', { name: '일반' }))
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  expect(form.getByRole('alert')).toHaveTextContent('공급대상을 하나 이상 고르세요.')
  expect(latest().rows).toHaveLength(1)
})

it('공급표에서 주택형의 연결 주택타입을 다른 주택타입으로 바꾸고 자동 연결로 되돌린다', () => {
  const { saved } = renderSupply(twoTypes())
  const link = screen.getByRole('combobox', { name: '39 · 전용 39.64㎡ 연결 주택타입' })
  // 자동 연결이면 저장할 때 이을 주택타입을 보인다.
  expect(within(link).getByRole('option', { name: /^자동/ })).toHaveTextContent('자동 · 39 · 전용 39.64㎡')
  fireEvent.change(link, { target: { value: '2' } })
  expect(saved().housingTypes.map(type => type.housingTypeId)).toEqual([2, 2])
  fireEvent.change(link, { target: { value: '' } })
  expect(saved().housingTypes.map(type => type.housingTypeId)).toEqual([1, 2])
})

it('주택형 추가에서 단지 주택타입을 고르면 그 이름·면적으로 더해 그 주택타입에 잇고, 공급대상은 이 공고의 일반을 먼저 고른다', () => {
  const { saved, latest } = renderSupply(oneType())
  fireEvent.click(screen.getByRole('button', { name: '주택형 추가' }))
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  expect(within(form.getByRole('group', { name: '공급대상' })).getAllByRole('checkbox', { checked: true }).map(box => box.parentElement?.textContent)).toEqual(['일반'])
  fireEvent.click(form.getByRole('checkbox', { name: '39 · 전용 39.94㎡' }))
  expect(form.queryByRole('textbox', { name: '주택형 이름' })).toBeNull()
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  expect(saved().housingTypes.map(type => [type.name, type.exclusiveArea, type.housingTypeId])).toEqual([['39', 39.64, 1], ['39', 39.94, 2]])
  // 이미 있는 '일반' 대상을 쓰므로 새 대상을 만들지 않는다.
  expect(latest().extraction.sheet.targets).toHaveLength(1)
})

/** 지금 공급정보에는 39.94㎡ 39형(모집 12)만 저장돼 있고, PDF에서는 rows만 읽은 공고. 단지에는 39형 주택타입이 둘 있다. */
function storedSecond39(rows: Parameters<typeof sheetResponse>[1], exclusiveArea = 39.94) {
  const found = scenario('hansville', sheetResponse('구미인의', rows))
  const current = { ...found.workspace.supply.sheet.housingTypes[0], key: 'row:900', id: 900, name: '39', complexName: '구미인의', exclusiveArea, housingComplexId: 77, housingTypeId: 2, announcementComplexId: null }
  found.workspace = { ...found.workspace, supply: { ...found.workspace.supply, announcementComplexes: [], sheet: { housingTypes: [current],
    targets: [{ key: 'target:900', id: 900, label: '일반', applicationCondition: '', groups: ['GENERAL'], displayOrder: 0 }],
    cells: [{ key: 'cell:900', id: 900, housingType: 'row:900', target: 'target:900', displayOrder: 0 }],
    quotas: [{ key: 'quota:900', id: 900, kind: 'WINNER', count: 12, members: ['cell:900'], adminModified: false }], leaseTerms: [] } } }
  found.housing = { 77: [{ id: 3, name: '51', exclusiveArea: 51.1, supplyArea: null }, { id: 1, name: '39', exclusiveArea: 39.64, supplyArea: null }, { id: 2, name: '39', exclusiveArea: 39.94, supplyArea: null }] }
  found.review = createReview(found.review.extraction, found.workspace, found.housing)
  if (found.review.complexes['구미인의'].housingComplexId !== 77) found.review = decideComplex(found.review, '구미인의', { ...found.review.complexes['구미인의'], chosen: true, housingComplexId: 77 }, found.housing[77])
  return found
}
const types39 = (sheet: ReturnType<typeof assembledSheet>) => sheet.housingTypes.filter(type => type.name === '39').map(type => [type.id, type.exclusiveArea, type.housingTypeId])

it.each([39.94, 39.9])('이름이 같은 단지 주택타입 여러 개를 한 번에 더하면 줄마다 다른 주택타입에 잇고, 지금 주택형(%s㎡)은 같은 주택타입의 줄이 이어받는다', storedArea => {
  const found = storedSecond39([{ name: '51', area: 51.1, count: 50 }], storedArea)
  const { saved, latest } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '주택형 추가' }))
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  expect(form.getByRole('checkbox', { name: '51 · 전용 51.1㎡ (표에 있음)' })).not.toBeChecked()
  fireEvent.click(form.getByRole('checkbox', { name: '39 · 전용 39.64㎡' }))
  fireEvent.click(form.getByRole('checkbox', { name: '39 · 전용 39.94㎡' }))
  fireEvent.click(form.getByRole('button', { name: '주택형 2개 추가' }))
  expect(types39(saved())).toEqual([[null, 39.64, 1], [900, 39.94, 2]])
  expect(types39(assembledSheet(rebaseReview(latest(), found.workspace, found.housing), found.workspace))).toEqual([[null, 39.64, 1], [900, 39.94, 2]])
})

it('이름만 같은 다른 단지 주택타입을 더해도 지금 주택형의 자리와 모집 수를 가져가지 않고, 초안을 다시 열어도 그대로다', () => {
  const found = storedSecond39([{ name: '51', area: 51.1, count: 50 }])
  const { latest } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '주택형 추가' }))
  const form = within(screen.getByRole('group', { name: '주택형 추가' }))
  fireEvent.click(form.getByRole('checkbox', { name: '39 · 전용 39.64㎡' }))
  fireEvent.click(form.getByRole('button', { name: '주택형 추가' }))
  for (const review of [latest(), rebaseReview(latest(), found.workspace, found.housing)]) {
    expect(review.rows.at(-1)!.existing).toBeNull()
    const sheet = assembledSheet(review, found.workspace), added = sheet.housingTypes.find(type => type.exclusiveArea === 39.64)!
    expect([added.id, added.housingTypeId]).toEqual([null, 1])
    expect(sheet.quotas.filter(quota => quota.members.some(key => sheet.cells.some(cell => cell.key === key && cell.housingType === added.key)))).toEqual([])
    // 표에 넣지 않은 39.94㎡는 저장하면 지울 주택형으로 알린다.
    expect(missingTypes(review, found.workspace).map(type => type.key)).toEqual(['row:900'])
  }
})

it('PDF가 이름이 같은 두 주택형을 읽으면 지금 주택형은 순서와 관계없이 면적이 같은 줄과 짝짓는다', () => {
  const found = storedSecond39([{ name: '39', area: 39.64, count: 10 }, { name: '39', area: 39.94, count: 20 }])
  expect(types39(assembledSheet(found.review, found.workspace))).toEqual([[null, 39.64, 1], [900, 39.94, 2]])
})

it('공급대상이 없는 공고에서 단지를 더하면 공급대상은 일반을 먼저 고르고 분류도 일반으로 둔다', async () => {
  const response = sheetResponse('구미인의', [])
  response.data.supplySheet.targets = []
  const found = scenario('hansville', response), sheet = found.workspace.supply.sheet
  // 지금 공급정보에도 대상이 없어 분류를 이어받을 대상이 없다.
  found.workspace = { ...found.workspace, supply: { ...found.workspace.supply, sheet: { ...sheet, housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } } }
  const { latest } = renderSupply(found)
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  expect(within(form.getByRole('group', { name: '공급대상' })).getAllByRole('checkbox', { checked: true }).map(box => box.parentElement?.textContent)).toEqual(['일반'])
  expect(form.queryByRole('textbox', { name: '새 공급대상 이름' })).toBeNull()
  fireEvent.change(form.getByRole('textbox', { name: '단지 이름' }), { target: { value: '구미인의' } })
  fireEvent.change(form.getByRole('textbox', { name: '주택형 이름' }), { target: { value: '39' } })
  await waitFor(() => expect(form.getByRole('button', { name: '단지 추가' })).toBeEnabled())
  fireEvent.click(form.getByRole('button', { name: '단지 추가' }))
  expect(latest().labels.map(entry => [entry.cells.find(cell => cell.field === 'label')?.value, entry.groups])).toEqual([['일반', ['GENERAL']]])
  expect(screen.queryByText('분류 없음')).toBeNull()
})

it('직접 고른 단지에서 두 39형을 전용면적별로 기존 주택타입에 연결한다', () => {
  const { saved } = renderSupply(twoTypes())
  fireEvent.click(screen.getAllByRole('button', { name: /주택형 값$/ })[1])
  expect(screen.getByText(/저장하면 '39'\(전용 39.94㎡\)에 연결/)).toBeVisible()
  expect(saved().housingTypes.map(type => type.housingTypeId)).toEqual([1, 2])
})

it('추출된 모집수가 없는 두 39형을 직접 묶어 50세대 한 번만 저장한다', () => {
  const found = twoTypes()
  const { saved, latest } = renderSupply(found)
  for (const input of screen.getAllByRole('textbox', { name: /일반 모집 수$/ })) fireEvent.change(input, { target: { value: '50' } })
  expect(screen.getByText(/모집 합 100/)).toBeVisible()
  fireEvent.click(screen.getAllByRole('button', { name: /모집 대상 묶기/ })[0])
  const picker = within(screen.getByRole('dialog', { name: '모집 대상 묶기' }))
  fireEvent.click(within(picker.getByRole('group', { name: /39.94㎡/ })).getByRole('checkbox'))
  expect(screen.getByText(/모집 합 50/)).toBeVisible()
  const sheet = saved()
  const restored = assembledSheet(rebaseReview(latest(), found.workspace, found.housing), found.workspace)
  expect(restored.quotas).toEqual(sheet.quotas)
  expect(restored.housingTypes.map(type => type.housingTypeId)).toEqual([1, 2])
  expect(sheet.cells).toHaveLength(2)
  expect(sheet.quotas).toEqual([expect.objectContaining({ kind: 'WINNER', count: 50, members: sheet.cells.map(cell => cell.key) })])
})

it('기존 공고의 두 39형 순서가 PDF와 반대여도 면적에 맞는 기존 행을 유지한다', () => {
  const response = sheetResponse('구미인의', [{ name: '39', area: 39.64, count: 10 }, { name: '39', area: 39.94, count: 20 }])
  const found = scenario('hansville', response, extracted => {
    const sheet = savedSheet(extracted, { id: 77, name: '구미인의' })
    sheet.housingTypes.forEach((type, index) => { type.displayOrder = 2 - index; type.housingTypeId = index + 1 })
    return sheet
  })
  const { saved } = renderSupply(found)
  expect(saved().housingTypes.map(type => [type.exclusiveArea, type.housingTypeId])).toEqual([[39.64, 1], [39.94, 2]])
})

it('두 39형의 예비 모집 묶음을 열기만 하면 값이 유지되고, 묶어도 일반 모집은 그대로 둔다', () => {
  const { saved } = renderSupply(twoTypes())
  fireEvent.change(screen.getByRole('textbox', { name: /39.64㎡ 일반 모집 수/ }), { target: { value: '7' } })
  fireEvent.click(screen.getByRole('button', { name: '예비 모집 칸 보이기' }))
  fireEvent.change(screen.getByRole('textbox', { name: /39.94㎡ 일반 예비 수/ }), { target: { value: '50' } })
  const before = saved().quotas.map(({ kind, count, members }) => ({ kind, count, members }))
  fireEvent.click(screen.getByRole('button', { name: /39.94㎡ 일반 예비 대상 묶기/ }))
  expect(saved().quotas).toMatchObject(before)
  const picker = within(screen.getByRole('dialog', { name: '예비 대상 묶기' }))
  fireEvent.click(within(picker.getByRole('group', { name: /39.64㎡/ })).getByRole('checkbox'))
  const sheet = saved()
  expect(sheet.quotas.filter(q => q.kind === 'WINNER')).toMatchObject([{ count: 7, members: [sheet.cells[0].key] }])
  expect(sheet.quotas.filter(q => q.kind === 'RESERVE')).toEqual([expect.objectContaining({ count: 50, members: expect.arrayContaining(sheet.cells.map(cell => cell.key)) })])
})

it('공급대상 한 줄을 빼도 같은 주택형의 나머지 칸과 모집 수가 유지된다', () => {
  const found = scenario('hansville', undefined, hansvilleLinked)
  const original = assembledSheet(found.review, found.workspace)
  found.review = addTargets(found.review, found.workspace, 0, ['고령자'])
  const { saved } = renderSupply(found)
  fireEvent.click(screen.getByRole('button', { name: '26A 고령자 공급대상 삭제' }))
  expect(screen.queryByDisplayValue('고령자')).not.toBeInTheDocument()
  expect(saved().cells).toEqual(original.cells)
  expect(saved().quotas).toEqual(original.quotas)
  expect(saved().targets).toEqual(original.targets)
})

it('면적만 적힌 이름을 함께 확인해도 다른 이름과 수량은 바꾸지 않는다', () => {
  const input = sheetResponse('익산한스빌', [{ name: '26.37', area: 26.37, count: 3 }, { name: '31.25', area: 31.25, count: 4 }, { name: '44A', area: 44.8, count: 5 }])
  const found = scenario('hansville', input)
  found.review = decideComplex(found.review, '익산한스빌', { ...found.review.complexes['익산한스빌'], housingComplexId: 3055, housingComplexName: '익산한스빌', chosen: true }, [])
  const { saved, latest } = renderSupply(found)
  fireEvent.click(screen.getByText('면적만 적힌 주택형명 2개 함께 확인'))
  fireEvent.click(screen.getByText('표시한 이름 모두 PDF 추출값 사용'))
  expect(pendingItems(latest()).filter(item => item.id.endsWith('.name'))).toEqual([])
  expect(saved().housingTypes.map(type => type.name)).toEqual(['26.37', '31.25', '44A'])
  expect(saved().quotas.map(quota => quota.count)).toEqual([3, 4, 5])
})

it('이름을 읽지 못한 주택형과 공급대상은 처음부터 확인할 것으로 세고, 공고문 표에서 찾은 값을 채우고 일반을 넣으면 확인이 풀린다', () => {
  const response = sheetResponse('익산한스빌', [{ name: '', area: 0, count: 10 }]), sheet = response.data.supplySheet
  Object.assign(sheet.housingTypes[0], { name: null, exclusiveArea: null })
  Object.assign(sheet.targets[0], { label: '' })
  sheet.leaseTerms = []
  sheet.evidence = [{ path: 'housingTypes[0]', page: 3, quote: '익산한스빌\t49\t10\t418,080\t41,808\t376,272\t49.45\t19.66' }]
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '익산한스빌', { ...found.review.complexes['익산한스빌'], chosen: true, housingComplexId: 3055 }, [])
  const { latest, saved } = renderSupply(found)
  const waiting = () => pendingItems(latest()).map(item => item.id)
  expect(waiting()).toContain('cell:housingTypes[0].name')

  fireEvent.click(within(screen.getByRole('region', { name: '공고문 표에서 찾은 빈 값' })).getByRole('button', { name: '모두 채우기' }))
  expect(waiting()).not.toContain('cell:housingTypes[0].name')
  expect(screen.queryByRole('region', { name: '공고문 표에서 찾은 빈 값' })).not.toBeInTheDocument()

  const before = waiting().length
  fireEvent.click(screen.getByRole('button', { name: /공급대상 이름을 일반\(으\)로 넣기$/ }))
  expect(waiting()).toHaveLength(before - 1)
  expect(saved().targets).toContainEqual(expect.objectContaining({ label: '일반', groups: ['GENERAL'] }))
  expect(saved().housingTypes).toContainEqual(expect.objectContaining({ name: '49', exclusiveArea: 49.45 }))
})

it('읽은 주택형이 없는 공고는 직접 입력을 바로 열어 공고문 단지 이름을 채우고, 주소로 정해진 단지를 이어 그 주택타입을 고르게 한다', async ({ onTestFinished }) => {
  onTestFinished(() => { vi.restoreAllMocks() })
  const api = await import('../management/api'), matching = await import('../ingest/supplyMatchingApi')
  const response = sheetResponse('구미인의', [])
  response.data.supplySheet.targets = []
  Object.assign(response.data, { complexes: [{ sourceComplexName: '구미인의', address: '경상북도 구미시 인의로 1', totalHouseholdCount: null, parkingCount: null }] })
  const found = scenario('hansville', response), sheet = found.workspace.supply.sheet
  found.workspace = { ...found.workspace, supply: { ...found.workspace.supply, announcementComplexes: [], sheet: { ...sheet, housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] } } }
  vi.spyOn(api, 'requestManagementApi').mockResolvedValue({ missingFromSheet: [], complexes: [{ sheetName: '구미인의', name: '구미인의', address: '경상북도 구미시 인의로 1', totalHouseholdCount: null, agencyComplex: null, outcome: 'LINKED', reason: null,
    housingComplexId: 77, housingComplexName: '구미인의 1단지', candidates: [{ housingComplexId: 77, name: '구미인의 1단지', roadAddress: null, supplyType: null, totalHouseholdCount: null, renamable: true, sameName: false }] }] })
  vi.spyOn(api, 'getManagementPage').mockResolvedValue({ items: [], page: 0, totalPages: 0, totalElements: 0, hasNext: false })
  vi.spyOn(api, 'getManagementDetail').mockResolvedValue({ ...found.workspace.detail, data: { address: { pnu: '123' } } })
  vi.spyOn(matching, 'getMatchingHousingTypes').mockResolvedValue([{ id: 55, name: '39A', exclusiveArea: 39.9, supplyArea: null }])
  const { latest } = renderSupply(found)
  const form = within(screen.getByRole('group', { name: '단지 추가' }))
  expect(form.getByRole('textbox', { name: '단지 이름' })).toHaveValue('구미인의')
  expect(await form.findByText('구미인의 1단지에 연결됨')).toBeVisible()
  fireEvent.click(form.getByRole('checkbox', { name: /^39A/ }))
  fireEvent.click(form.getByRole('button', { name: '단지 추가' }))
  expect(latest().complexes['구미인의']).toMatchObject({ housingComplexId: 77 })
  expect(latest().rows.at(-1)?.cells.find(cell => cell.field === 'housingTypeId')?.value).toBe(55)
})

it('주택형 표기와 신청 조건은 값 창을 열지 않고 공고문 값이 맞다고 답할 수 있다', () => {
  const response = sheetResponse('익산한스빌', [{ name: '26.37', area: 26.37, count: 5 }]), sheet = response.data.supplySheet
  Object.assign(sheet.targets[0], { applicationCondition: '소득 50% 이하' })
  sheet.evidence.push({ path: 'targets[0].label', page: 3, quote: '일반' })
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '익산한스빌', { ...found.review.complexes['익산한스빌'], chosen: true, housingComplexId: 3055 }, [])
  const { latest, saved } = renderSupply(found)
  const waiting = () => pendingItems(latest()).map(item => item.id)
  expect(waiting()).toContain('cell:housingTypes[0].name')
  fireEvent.click(screen.getByRole('button', { name: /주택형 표기가 공고문과 같음$/ }))
  expect(waiting()).not.toContain('cell:housingTypes[0].name')
  expect(screen.queryByRole('region', { name: '주택형 1 값' })).not.toBeInTheDocument()
  const before = waiting().length
  expect(screen.getByText('신청 조건: 소득 50% 이하')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '일반 신청 조건이 공고문과 같음' }))
  expect(waiting()).toHaveLength(before - 1)
  expect(saved().targets).toContainEqual(expect.objectContaining({ applicationCondition: '소득 50% 이하' }))
})
it('같은 주택형에 이름이 같은 공급대상이 둘이면 서로 다른 신청 조건만 줄에 보인다', () => {
  const response = sheetResponse('단지', [{ name: '46A', area: 46.7, count: 15 }]), sheet = response.data.supplySheet, [target] = sheet.targets, [cell] = sheet.cells
  const twin = (key: string, supply: string) => ({ ...target, key, label: '신혼부부', applicationCondition: `무주택세대구성원 · ${supply}` })
  Object.assign(sheet, { targets: [twin('t0', '우선공급'), twin('t1', '일반공급')] })
  sheet.cells = ['t0', 't1'].map(key => ({ ...cell, target: key }))
  sheet.quotas = []; sheet.leaseTerms = []
  sheet.evidence = ['housingTypes[0]', 'targets[0]', 'targets[1]'].map(path => ({ path, page: 2, quote: '46A\t신혼부부\t우선공급 일반공급' }))
  renderSupply(scenario('hansville', response))
  expect(screen.getAllByRole('textbox', { name: /공급대상 \d 이름$/ }).map(input => input.closest('td')!.querySelector('small')?.textContent)).toEqual([expect.stringMatching(/우선공급$/), expect.stringMatching(/일반공급$/)])
})
it('확인할 것을 마쳤어도 빈 보증금·월세가 있으면 상태 줄에 주택형과 함께 알리고, 장기전세면 월세는 묻지 않는다', () => {
  const response = sheetResponse('익산한스빌', [{ name: '26A', area: 26.5195, count: 20 }])
  response.data.supplySheet.leaseTerms = []
  const { review, workspace } = scenario('hansville', response, hansvilleLinked)
  const status = (jeonse: boolean) => { const view = render(<SupplyStatus review={review} workspace={workspace} jeonse={jeonse} pending={[]} onNext={() => {}} />), text = view.container.textContent; view.unmount(); return text }
  expect(status(false)).toMatch(/빈 값이 있습니다.*보증금.*26A.*월 임대료.*26A/)
  expect(status(true)).toMatch(/빈 값이 있습니다.*보증금.*26A/)
  expect(status(true)).not.toContain('월 임대료')
})

/** 워커가 26A의 모집수와 36A의 전용면적이 공고문에 있는데 읽지 못했다고 알린 공급표. 26A는 예비자 수만 읽었다. */
function unreadValues() {
  const response = sheetResponse('가람', [{ name: '26A', area: 26.37, count: 5 }, { name: '36A', area: 36.2, count: 7 }]), sheet = response.data.supplySheet
  sheet.quotas[0].kind = 'RESERVE'
  Object.assign(sheet.housingTypes[1], { exclusiveArea: null })
  Object.assign(sheet, { unresolvedFields: [{ path: 'cells[0].winner', reason: '원문 표에는 모집수가 있지만 추출 값이 비어 있음' }, { path: 'housingTypes[1].exclusiveArea', reason: '원문 표에는 전용면적이 있지만 추출 값이 비어 있음' }] })
  const extraction = extractionOf(response), workspace = workspaceOf(rowsSheet([]))
  return { extraction, workspace, housing: {}, review: createReview(extraction, workspace, { 1: [] }, linkedResolutions({ 가람: [1, '가람'] })) }
}

it('공고문에 있는데 읽지 못한 모집수와 전용면적은 확인할 칸으로 알리고, 적은 값을 저장한다', () => {
  const found = unreadValues()
  expect(pendingItems(found.review).map(item => item.id)).toEqual(['target:0:0', 'cell:housingTypes[1].exclusiveArea'])
  const { latest, saved } = renderSupply(found)

  const winner = screen.getByRole('textbox', { name: '26A 일반 모집 수' })
  expect(winner).toHaveAttribute('data-pending', 'true')
  fireEvent.focus(winner)
  expect(screen.getByRole('note')).toHaveTextContent('원문 표에는 모집수가 있지만 추출 값이 비어 있음')
  fireEvent.change(winner, { target: { value: '3' } })
  openDetail('36A')
  expect(screen.getByText('원문 표에는 전용면적이 있지만 추출 값이 비어 있음')).toBeInTheDocument()
  const area = screen.getByRole('group', { name: /전용면적.*반영 방법$/ }).closest<HTMLElement>('[data-review-id]')!
  expect(area).toHaveAttribute('data-pending', 'true')
  fireEvent.click(within(area).getByRole('button', { name: '값 직접 입력' }))
  fireEvent.change(within(area).getByRole('textbox', { name: /전용면적/ }), { target: { value: '36.2' } })

  expect(pendingItems(latest())).toEqual([])
  expect(saved().quotas.map(quota => [quota.kind, quota.count])).toEqual(expect.arrayContaining([['WINNER', 3], ['RESERVE', 5], ['WINNER', 7]]))
  expect(saved().housingTypes.map(type => type.exclusiveArea)).toEqual([26.37, 36.2])
})

it('읽지 못한 모집수는 비워 두기로 정해도 확인을 마친다', () => {
  const { latest } = renderSupply(unreadValues())
  fireEvent.focus(screen.getByRole('textbox', { name: '26A 일반 모집 수' }))
  fireEvent.click(within(screen.getByRole('group', { name: '모집 값 고르기' })).getByRole('button', { name: /^비워 두기/ }))
  expect(pendingItems(latest()).map(item => item.id)).toEqual(['cell:housingTypes[1].exclusiveArea'])
})

/** 공고문에서 수를 누르면 usePdfNumberPick이 고르던 칸에 보내는 사건 */
const pick = (input: HTMLElement, number: Partial<PdfNumber>) => fireEvent(input, new CustomEvent(pdfNumberEvent, { bubbles: true, detail: { decrease: false, inManwon: false, lease: null, ...number } }))
/** 한 단지의 첫 줄에서 이름이 label로 끝나는 입력칸 */
const firstInput = (label: string) => screen.getAllByRole<HTMLInputElement>('textbox', { name: new RegExp(` ${label}$`) })[0]
/** unit은 공고문에서 복사할 때 usePdfNumberPick이 함께 싣는 금액 단위다. 다른 프로그램에서 복사한 글에는 없다. */
const pasteInto = (input: HTMLElement, text: string, unit = '') => fireEvent.paste(input, { clipboardData: { getData: (type: string) => type === copiedUnitType ? unit : text } })

it('Enter와 위아래 화살표로 같은 열의 입력칸을 오가고, 한글을 조합하는 Enter로는 옮기지 않는다', () => {
  renderSupply(scenario('hansville'))
  const deposits = screen.getAllByRole<HTMLInputElement>('textbox', { name: / 보증금$/ })
  deposits[0].focus()
  fireEvent.keyDown(deposits[0], { key: 'Enter', isComposing: true })
  expect(deposits[0]).toHaveFocus()
  fireEvent.keyDown(deposits[0], { key: 'Enter' })
  expect(deposits[1]).toHaveFocus()
  fireEvent.keyDown(deposits[1], { key: 'ArrowUp' })
  expect(deposits[0]).toHaveFocus()
  fireEvent.keyDown(deposits[0], { key: 'ArrowDown' })
  fireEvent.keyDown(deposits[1], { key: 'Enter', shiftKey: true })
  expect(deposits[0]).toHaveFocus()
})

it('공고문 임대조건표의 한 줄을 붙여넣으면 그 대상의 보증금·월세·전환보증금을 함께 넣는다', () => {
  const { latest, changed } = renderSupply(scenario('hansville'))
  const texts = (label: string) => screen.getAllByRole<HTMLInputElement>('textbox', { name: new RegExp(` ${label}$`) }).map(input => input.value)
  const others = texts('보증금').slice(1)
  // 월세 칸에 붙여넣어도 줄 전체를 읽는다.
  pasteInto(screen.getAllByRole('textbox', { name: / 월세$/ })[0], '39 3 20 19,760\n500\n(정액)\n19,260 99,780\n(+)7,000 26,760 64,780')
  expect(changed).toHaveBeenCalledTimes(1)
  expect([texts('보증금')[0], texts('월세')[0], texts('전환보증금')[0]]).toEqual(['19,760,000', '99,780', '7,000,000'])
  expect(texts('보증금').slice(1)).toEqual(others)
  expect(latest().rows[0].targets[0].cells.find(cell => cell.field === 'rentalDeposit')).toMatchObject({ mode: 'manual', input: '19760000' })
})

it('숫자만 붙여넣으면 공고문에서 복사할 때 실은 단위로 읽고, 단위를 몰랐거나 만원으로 읽었으면 알린다', () => {
  renderSupply(scenario('hansville'))
  const first = (label: string) => screen.getAllByRole<HTMLInputElement>('textbox', { name: new RegExp(` ${label}$`) })[0]
  const guessed = () => screen.queryByText(/금액 단위를 몰라 천원으로 읽었습니다/)
  // 쪽에 적힌 만원이 자산 기준처럼 다른 표의 단위면 보증금이 10배가 된다.
  const manwon = () => screen.queryByText(/금액 단위를 만원으로 읽었습니다/) !== null
  // 보증금은 만원, 월세는 원으로 적은 표
  pasteInto(first('보증금'), '3,000 300 2,700 120,000', '10000')
  expect([first('보증금').value, first('월세').value, guessed(), manwon()]).toEqual(['30,000,000', '120,000', null, true])
  // 같은 쪽의 원 단위 보증금은 적힌 그대로라 알리지 않는다.
  pasteInto(first('보증금'), '30,000,000 3,000,000 27,000,000 120,000', '10000')
  expect([first('보증금').value, manwon()]).toEqual(['30,000,000', false])
  pasteInto(first('보증금'), '19,760 500 19,260 99,780', '1000')
  expect([first('보증금').value, guessed(), manwon()]).toEqual(['19,760,000', null, false])
  pasteInto(first('보증금'), '3,000 300 2,700 120,000')
  expect(first('보증금')).toHaveValue('3,000,000')
  expect(guessed()).toBeInTheDocument()
  // 머리글까지 복사하면 그 글에 적힌 단위로 읽는다.
  pasteInto(first('보증금'), '임대보증금(만원) 계 계약금 잔금 월임대료(원) 3,000 300 2,700 120,000')
  expect([first('보증금').value, guessed()]).toEqual(['30,000,000', null])
})

it('임대조건을 읽지 못했거나 여러 줄이면 넣지 않고 알리고, 고치면 알림을 지운다', () => {
  const { changed } = renderSupply(scenario('hansville'))
  const input = screen.getAllByRole('textbox', { name: / 보증금$/ })[0]
  pasteInto(input, '32,000 31,500 161,600')
  expect(screen.getByText('붙여넣은 글에서 임대조건을 읽지 못해 넣지 않았습니다.')).toBeInTheDocument()
  pasteInto(input, '32,000 161,600\n(+)19,000 51,000 66,600\n30,400 153,520\n(+)18,000 48,400 63,520')
  expect(screen.getByText('임대조건이 2줄입니다. 한 줄씩 복사해 붙여넣으세요.')).toBeInTheDocument()
  // 두 줄 가운데 뒷줄만 식으로 읽힌다. 고른 칸이 앞줄이면 다른 대상의 금액이 들어간다.
  pasteInto(input, '32,000 31,500 161,600\n30,400 29,900 153,520\n(+)18,000 48,400 63,520')
  expect(screen.getByText('읽지 못한 금액이 섞여 있어 넣지 않았습니다. 한 줄만 복사해 붙여넣으세요.')).toBeInTheDocument()
  expect(changed).not.toHaveBeenCalled()
  fireEvent.change(input, { target: { value: '1000' } })
  expect(screen.queryByText(/복사해 붙여넣으세요/)).not.toBeInTheDocument()
})

it('공고문에서 누른 보증금은 확인한 월세·전환보증금과 함께 한 번에 넣고, 확인하지 못하면 그 금액만 넣는다', () => {
  const { latest, changed } = renderSupply(scenario('hansville'))
  const first = (label: string) => screen.getAllByRole<HTMLInputElement>('textbox', { name: new RegExp(` ${label}$`) })[0]
  const before = first('월세').value
  pick(first('보증금'), { value: 24_000, amount: 24_000_000, lease: null })
  expect([first('보증금').value, first('월세').value]).toEqual(['24,000,000', before])
  pick(first('보증금'), { value: 19_760, amount: 19_760_000, lease: { rentalDeposit: 19_760_000, monthlyRent: 99_780, convertedDeposit: 7_000_000 } })
  expect([first('보증금').value, first('월세').value, first('전환보증금').value]).toEqual(['19,760,000', '99,780', '7,000,000'])
  expect(changed).toHaveBeenCalledTimes(2)
  expect(latest().rows[0].targets[0].cells.find(cell => cell.field === 'monthlyRent')).toMatchObject({ mode: 'manual', input: '99780' })
})

it('공고문에서 누른 수를 고른 칸에 맞게 넣고, 월세가 아니거나 단위를 모르면 넣지 않고 알린다', () => {
  const { changed } = renderSupply(scenario('hansville'))
  const first = (label: string) => screen.getAllByRole<HTMLInputElement>('textbox', { name: new RegExp(` ${label}$`) })[0]
  pick(first('모집 수'), { value: 37, amount: 37_000, lease: null })
  expect(first('모집 수')).toHaveValue('37')
  // 월세는 천원 단위로 적지 않으므로 적힌 그대로 넣는다.
  pick(first('월세'), { value: 161_600, amount: 161_600_000, lease: null })
  expect(first('월세')).toHaveValue('161,600')
  changed.mockClear()
  pick(first('월세'), { value: 500, amount: 500_000, lease: null })
  expect(screen.getByText('월세로 볼 수 없는 금액이라 넣지 않았습니다.')).toBeInTheDocument()
  pick(first('보증금'), { value: 1_292, amount: null, lease: null })
  expect(screen.getByText('금액 단위를 알 수 없어 넣지 않았습니다.')).toBeInTheDocument()
  expect(changed).not.toHaveBeenCalled()
})

it('금액 하나만 붙여넣으면 입력칸의 보통 붙여넣기에 맡긴다', () => {
  const { changed } = renderSupply(scenario('hansville'))
  const input = screen.getAllByRole('textbox', { name: / 보증금$/ })[0]
  expect(pasteInto(input, '19,760,000')).toBe(true)
  // 월세는 어느 표나 원 단위다.
  expect(pasteInto(firstInput('월세'), '99,780', '1000')).toBe(true)
  expect(pasteInto(firstInput('모집 수'), '37명', '1000')).toBe(true)
  expect(changed).not.toHaveBeenCalled()
})

it('천원·만원 표에서 복사한 금액 하나도 원 단위로 바꿔 넣고, 단위를 모르거나 만원이면 알린다', () => {
  renderSupply(scenario('hansville'))
  pasteInto(firstInput('보증금'), '19,760', '1000')
  expect(firstInput('보증금')).toHaveValue('19,760,000')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  pasteInto(firstInput('보증금'), '(+)1,976', '10000')
  expect(firstInput('보증금')).toHaveValue('19,760,000')
  expect(screen.getByRole('alert')).toHaveTextContent('금액 단위를 만원으로 읽었습니다.')
  pasteInto(firstInput('전환보증금'), '900,000')
  expect(firstInput('전환보증금')).toHaveValue('900,000')
  expect(screen.getByRole('alert')).toHaveTextContent('금액 단위를 몰라 적힌 그대로 넣었습니다. 공고문과 대조하세요.')
})

it('감액 금액과 수가 여럿인 모집 수는 넣지 않고, 까닭을 그 칸에 알린다', () => {
  const { changed } = renderSupply(scenario('hansville'))
  const toldAt = (label: string) => within(firstInput(label).closest('td')!).getByRole('alert')
  pasteInto(firstInput('전환보증금'), '(-)16,000', '1000')
  expect(toldAt('전환보증금')).toHaveTextContent('감액 금액이라 넣지 않았습니다.')
  pick(firstInput('보증금'), { value: 16_000, amount: 16_000_000, decrease: true })
  expect(toldAt('보증금')).toHaveTextContent('감액 금액이라 넣지 않았습니다.')
  pick(firstInput('모집 수'), { value: 16_000, amount: 16_000_000, decrease: true })
  expect(toldAt('모집 수')).toHaveTextContent('감액 금액이라 넣지 않았습니다.')
  pasteInto(firstInput('모집 수'), '26 37')
  expect(toldAt('모집 수')).toHaveTextContent('수가 여럿이라 넣지 않았습니다. 한 칸만 복사해 붙여넣으세요.')
  expect(changed).not.toHaveBeenCalled()
})

it('전세형 공고에서는 줄을 넣어도 월세를 넣지 않는다', () => {
  renderSupply(scenario('hansville'), undefined, { jeonse: true })
  const rent = firstInput('월세').value
  // 보증금·계약금·잔금 다음의 40,000은 전세형 줄에서 월세가 아니다.
  pasteInto(firstInput('보증금'), '72,000 14,400 57,600 40,000', '1000')
  expect([firstInput('보증금').value, firstInput('월세').value]).toEqual(['72,000,000', rent])
  pick(firstInput('보증금'), { value: 73_000, amount: 73_000_000, lease: { rentalDeposit: 73_000_000, monthlyRent: 40_000, convertedDeposit: null } })
  expect([firstInput('보증금').value, firstInput('월세').value]).toEqual(['73,000,000', rent])
})

it('공고문에서 누른 줄에 전환보증금이 없거나 만원으로 읽었으면 붙여넣을 때처럼 알린다', () => {
  renderSupply(scenario('hansville'))
  pick(firstInput('보증금'), { value: 19_760, amount: 19_760_000, lease: { rentalDeposit: 19_760_000, monthlyRent: 99_780, convertedDeposit: 7_000_000 } })
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  pick(firstInput('보증금'), { value: 1_292, amount: 12_920_000, inManwon: true, lease: { rentalDeposit: 12_920_000, monthlyRent: 80_750, convertedDeposit: null } })
  expect(firstInput('전환보증금')).toHaveValue('7,000,000')
  expect(screen.getByRole('alert')).toHaveTextContent('금액 단위를 만원으로 읽었습니다. 보증금을 공고문과 대조하세요. 전환보증금은 함께 읽지 못해 그대로 두었습니다.')
  pick(firstInput('전환보증금'), { value: 400, amount: 4_000_000, inManwon: true })
  expect(screen.getByRole('alert')).toHaveTextContent('금액 단위를 만원으로 읽었습니다.')
})

it('읽은 이름을 한 번에 넣는 버튼은 실제로 바뀌는 줄 수를 적는다', () => {
  const response = sheetResponse('단지', [{ name: '31A', area: 31.84, count: 16 }, { name: '39A', area: 39.84, count: 20 }]), sheet = response.data.supplySheet
  // 두 주택형이 같은 대상을 쓰고, 추출이 그 대상의 이름을 확인하지 못했다.
  sheet.cells = sheet.cells.map(cell => ({ ...cell, target: sheet.targets[0].key }))
  sheet.targets = [{ ...sheet.targets[0], label: '다자녀 가구 등' }]
  sheet.unresolvedFields = [{ path: 'targets[0].label', reason: '원문 표 열에서 확인되지 않음' }] as unknown as typeof sheet.unresolvedFields
  const { latest } = renderSupply({ ...scenario('hansville'), review: createReview(extractionOf(response), scenario('hansville').workspace, {}) })
  fireEvent.click(screen.getAllByRole('button', { name: /공급대상 이름을 다자녀 가구 등\(으\)로 넣기$/ }).find(button => button.textContent === '‘다자녀 가구 등’ 2줄에 넣기')!)
  expect([0, 1].map(cell => targetName(latest(), cell))).toEqual(['다자녀 가구 등', '다자녀 가구 등'])
})

it('공급대상 이름을 고치고 칸을 떠나면 분류도 새 이름에 맞추고, 관리자가 따로 고른 분류는 남긴다', () => {
  const { latest } = renderSupply(scenario('hansville'))
  const groups = () => latest().labels[0].groups
  const rename = (name: string) => {
    const input = screen.getAllByRole('textbox', { name: /공급대상 1 이름$/ })[0]
    fireEvent.focus(input); fireEvent.change(input, { target: { value: name } }); fireEvent.blur(input)
  }
  rename('신혼부부')
  rename('신혼부부·한부모가족')
  expect(groups()).toEqual(['NEWLYWED', 'SINGLE_PARENT'])
  // 분류를 정할 수 없는 이름에 앞 이름의 분류를 남기지 않는다.
  rename('청년 창업인')
  expect(groups()).toEqual([])
  rename('고령자')
  expect(groups()).toEqual(['ELDERLY'])
  fireEvent.click(screen.getAllByRole('button', { name: '고령자 분류·신청 조건 고치기' })[0])
  fireEvent.click(screen.getByRole('button', { name: '주거약자용' }))
  rename('청년')
  expect(groups()).toEqual(['ELDERLY', 'HOUSING_VULNERABLE'])
})

it('확인하지 못해 비워 둔 이름에 읽은 것과 다른 이름을 적으면, 읽은 이름으로 정한 분류를 새 이름에 맞춘다', () => {
  const response = sheetResponse('구미인의', [{ name: '39', area: 39.64, count: 1 }]), sheet = response.data.supplySheet
  Object.assign(sheet.targets[0], { label: '신혼부부', targetGroups: ['NEWLYWED'] })
  Object.assign(sheet, { unresolvedFields: [{ path: 'targets[0].label', reason: '원문 표 열에서 확인되지 않음' }] })
  const { latest } = renderSupply(scenario('hansville', response))
  const input = screen.getAllByRole('textbox', { name: /공급대상 1 이름$/ })[0]
  expect(input).toHaveValue('')
  fireEvent.focus(input); fireEvent.change(input, { target: { value: '고령자' } }); fireEvent.blur(input)
  expect(latest().labels[0].groups).toEqual(['ELDERLY'])
})

/** 예비입주자만 모집하는 공고의 공급표. 26형은 한 대상이 20, 39형은 두 대상이 함께 50이고 예비 수를 모집수와 같은 수로 받는다. */
function waitlistSheet(reserve = 20) {
  const response = sheetResponse('양산물금2', [{ name: '26', area: 26.17, count: 20 }, { name: '39', area: 39.68, count: 50 }]), sheet = response.data.supplySheet
  sheet.targets.push({ key: 't1', label: '고령자', applicationCondition: null })
  sheet.cells.push({ housingType: 'h1', target: 't1' })
  sheet.quotas[1].members.push({ housingType: 'h1', target: 't1' })
  sheet.quotas.push({ ...sheet.quotas[0], kind: 'RESERVE', count: reserve }, { ...sheet.quotas[1], kind: 'RESERVE' })
  sheet.evidence.push({ path: 'targets[1].label', page: 3, quote: '39 고령자' }, { path: 'quotas[2].count', page: 3, quote: `26 ${reserve}` }, { path: 'quotas[3].count', page: 3, quote: '39 50' })
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '양산물금2', { ...found.review.complexes['양산물금2'], chosen: true, housingComplexId: 77 }, [])
  return found
}
const countInputs = (kind: string) => screen.queryAllByRole<HTMLInputElement>('textbox', { name: new RegExp(`${kind} 수$`) }).map(input => input.value)

it('예비입주자만 모집하는 공고에서 예비 수가 모집수와 같으면 예비 열을 접고, 모집수를 고치면 예비 수도 함께 저장한다', () => {
  const { saved } = renderSupply(waitlistSheet(), () => {}, { waitlistOnly: true })
  expect([countInputs('모집'), countInputs('예비')]).toEqual([['20', '50'], []])
  const [own, shared] = screen.getAllByRole('textbox', { name: /모집 수$/ })
  for (const [input, values] of [[own, ['', '2', '25']], [shared, ['', '6', '60']]] as const) for (const value of values) {
    fireEvent.change(input, { target: { value } })
    expect(countInputs('예비')).toEqual([])
  }
  expect(saved().quotas.map(quota => [quota.kind, quota.count, quota.members.length])).toEqual([['WINNER', 25, 1], ['WINNER', 60, 2], ['RESERVE', 25, 1], ['RESERVE', 60, 2]])
  fireEvent.click(screen.getByRole('button', { name: '예비 모집 칸 보이기' }))
  expect(countInputs('예비')).toEqual(['25', '60'])
})

it('예비 묶음이 없는 공고도 모집수를 지웠다 다시 적으면 예비 수를 함께 저장하고, 여러 칸이 함께 쓰는 수는 한 칸에만 적지 않는다', () => {
  const response = waitlistSheet()
  const sheet = response.review.extraction.sheet
  response.review = { ...response.review, shared: response.review.shared.filter(entry => sheet.quotas[entry.quota].kind !== 'RESERVE'), extraction: { ...response.review.extraction, sheet: { ...sheet, quotas: sheet.quotas.filter(quota => quota.kind !== 'RESERVE') } } }
  const { saved } = renderSupply(response, () => {}, { waitlistOnly: true })
  const [own, shared] = screen.getAllByRole('textbox', { name: /모집 수$/ })
  for (const [input, values] of [[own, ['', '2', '25']], [shared, ['', '60']]] as const) for (const value of values) fireEvent.change(input, { target: { value } })
  expect(countInputs('예비')).toEqual([])
  expect(saved().quotas.map(quota => [quota.kind, quota.count, quota.members.length])).toEqual([['WINNER', 25, 1], ['WINNER', 60, 2], ['RESERVE', 25, 1]])
})

it('주택형이 함께 쓰는 모집수를 고쳐도, 그 가운데 한 칸만의 예비 수는 덮지 않는다', () => {
  const response = sheetResponse('양산물금2', [{ name: '39', area: 39.68, count: 25 }]), sheet = response.data.supplySheet, [all] = sheet.quotas
  sheet.targets.push({ key: 't1', label: '고령자', applicationCondition: null })
  sheet.cells.push({ housingType: 'h0', target: 't1' })
  sheet.evidence.push({ path: 'targets[1].label', page: 3, quote: '39 고령자' }, { path: 'quotas[1].count', page: 3, quote: '39 5' }, { path: 'quotas[2].count', page: 3, quote: '39 5' })
  const first = [all.members[0]]
  sheet.quotas = [{ ...all, members: [...first, { housingType: 'h0', target: 't1' }] }, { ...all, count: 5, members: first }, { ...all, kind: 'RESERVE', count: 5, members: first }]
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '양산물금2', { ...found.review.complexes['양산물금2'], chosen: true, housingComplexId: 77 }, [])
  const { latest } = renderSupply(found, () => {}, { waitlistOnly: true })
  expect(countInputs('예비')).toEqual([])
  fireEvent.change(screen.getAllByRole<HTMLInputElement>('textbox', { name: /모집 수$/ }).find(input => input.value === '25')!, { target: { value: '40' } })
  expect(assembledSheet(latest(), found.workspace).quotas.filter(quota => quota.kind === 'RESERVE').map(quota => [quota.count, quota.members.length])).toEqual([[5, 1]])
  expect(countInputs('예비')).toEqual([])
})

it('예비 열을 접어 둔 공고에서 모집 대상을 묶거나 풀면 예비도 똑같이 묶어, 예비 열이 나타나지 않는다', () => {
  // 한 대상에만 수를 적은 뒤 다른 대상을 묶는다. 양산 공고처럼 빠진 주택형을 직접 더해 채우는 순서다.
  const response = sheetResponse('양산물금2', [{ name: '39', area: 39.68, count: 1 }]), sheet = response.data.supplySheet
  sheet.targets.push({ key: 't1', label: '고령자', applicationCondition: null })
  sheet.cells.push({ housingType: 'h0', target: 't1' })
  sheet.evidence.push({ path: 'targets[1].label', page: 3, quote: '39 고령자' })
  const found = scenario('hansville', response)
  found.review = decideComplex(found.review, '양산물금2', { ...found.review.complexes['양산물금2'], chosen: true, housingComplexId: 77 }, [])
  const { saved } = renderSupply(found, () => {}, { waitlistOnly: true }), counts = () => saved().quotas.map(quota => [quota.kind, quota.count, quota.members.length])
  fireEvent.change(screen.getAllByRole('textbox', { name: /모집 수$/ })[0], { target: { value: '50' } })
  fireEvent.click(screen.getAllByRole('button', { name: /모집 대상 묶기$/ })[0])
  fireEvent.click(within(screen.getByRole('dialog', { name: '모집 대상 묶기' })).getByRole('checkbox', { name: '고령자' }))
  expect(countInputs('예비')).toEqual([])
  expect(counts()).toEqual([['WINNER', 50, 2], ['RESERVE', 50, 2]])

  // 묶은 수를 고치고 다시 풀어도 예비가 따라온다. 풀면 첫 대상의 모집수는 묶기 전에 적은 수로 돌아간다.
  fireEvent.change(screen.getByRole('textbox', { name: /모집 수$/ }), { target: { value: '60' } })
  expect(counts()).toEqual([['WINNER', 60, 2], ['RESERVE', 60, 2]])
  fireEvent.click(within(screen.getByRole('dialog', { name: '모집 대상 묶기' })).getByRole('checkbox', { name: '고령자' }))
  fireEvent.change(screen.getAllByRole('textbox', { name: /모집 수$/ })[1], { target: { value: '7' } })
  expect(countInputs('예비')).toEqual([])
  expect(counts()).toEqual([['WINNER', 50, 1], ['WINNER', 7, 1], ['RESERVE', 50, 1], ['RESERVE', 7, 1]])
})

it('예비 수가 모집수와 다르면 예비 열을 보이고, 모집수를 고쳐도 예비 수는 그대로 둔다', () => {
  const { latest } = renderSupply(waitlistSheet(3), () => {}, { waitlistOnly: true })
  expect(countInputs('예비')).toEqual(['3', '50'])
  const [reserve] = screen.getAllByRole('textbox', { name: /예비 수$/ })
  // 두 수가 같아져도 적고 있던 칸이 사라지지 않는다.
  fireEvent.change(reserve, { target: { value: '20' } })
  expect(countInputs('예비')).toEqual(['20', '50'])
  fireEvent.change(screen.getAllByRole('textbox', { name: /모집 수$/ })[0], { target: { value: '7' } })
  expect(countInputs('예비')).toEqual(['20', '50'])
  expect(latest().rows[0].targets[0].cells.find(cell => cell.field === 'reserve')?.value).toBe(20)
})

it('입주자와 예비입주자를 함께 모집하면 두 수가 같아도 예비 열을 보인다', () => {
  renderSupply(waitlistSheet())
  expect(countInputs('예비')).toEqual(['20', '50'])
})
