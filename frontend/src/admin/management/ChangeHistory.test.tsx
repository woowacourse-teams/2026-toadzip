import { fireEvent, render, screen, within } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { sampleSheet } from '../supply/fixtures/sheet'
import { setMembersCount, updateHousingType } from '../supply/sheetEdits'
import { ChangeHistory } from './ChangeHistory'
import { getManagementHistory } from './api'
import { newWindowName } from '../../test/newWindowName'

vi.mock('./api', async original => ({ ...(await original<typeof import('./api')>()), getManagementHistory: vi.fn() }))
beforeEach(() => vi.mocked(getManagementHistory).mockReset())

it('원천 비교 수정은 변경값과 당시 원천 근거를 분리해 표시한다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 2, action: 'UPDATE_COMPARED', actor: '운영자', occurredAt: '2026-10-15T00:00:00Z',
    beforeValue: JSON.stringify({ totalHouseholdCount: 10, version: 1 }),
    afterValue: JSON.stringify({ totalHouseholdCount: 120, version: 2, comparisonEvidence: { note: '단지 전체 범위 확인', sources: [
      { category: 'MYHOME_COMPLEX', data: { name: '두꺼비 원천', collectedAt: '2026-10-08T00:00:00Z', raw: { hshld_co: 120 } } },
    ] } }),
  }])
  render(<ChangeHistory resource="complexes" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /원천 비교 후 수정 · 운영자/ }))
  expect(screen.getByRole('table', { name: '수정한 항목' })).not.toHaveTextContent('comparisonEvidence')
  const evidence = screen.getByRole('region', { name: '확인한 DB 원천 근거' })
  expect(evidence).toHaveTextContent('단지 전체 범위 확인')
  expect(evidence).toHaveTextContent('두꺼비 원천')
  fireEvent.click(within(evidence).getByText('수정 당시 원천 값'))
  expect(within(evidence).getByRole('table')).toHaveTextContent('120')
})

it('공고 이력은 바뀐 값만 보여주고 전체 기록을 나열하지 않는다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 1, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: '{"name":"기존 이름","supplyRows":[{"amount":0,"enabled":false}]}',
    afterValue: '{"name":"새 이름","originalUrl":"https://example.com/notice"}',
  }])
  const { container } = render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  expect(screen.getByRole('table', { name: '수정한 항목' })).toHaveTextContent('새 이름')
  expect(screen.queryByText('전체 기록 보기')).not.toBeInTheDocument()
  expect(container.querySelector('pre')).toBeNull()
})

it('단지 이력은 전체 기록을 경로·값 표로 펼쳐 볼 수 있다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 1, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: '{"name":"기존 이름","supplyRows":[{"amount":0,"enabled":false}]}',
    afterValue: '{"name":"새 이름","originalUrl":"https://example.com/notice"}',
  }])
  render(<ChangeHistory resource="complexes" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  fireEvent.click(screen.getByText('전체 기록 보기'))
  const before = screen.getByRole('table', { name: '변경 전' })
  expect(within(before).getByRole('row', { name: 'supplyRows[0].amount 0' })).toBeVisible()
  expect(within(screen.getByRole('table', { name: '변경 후' })).getByRole('link', { name: newWindowName('https://example.com/notice') })).toBeVisible()
})

it('바뀐 값만 먼저 보여주고 PDF 근거를 읽기 쉬운 이름으로 표시한다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 1, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: JSON.stringify({ name: '같은 이름', totalHouseholdCount: 80, version: 1 }),
    afterValue: JSON.stringify({ name: '같은 이름', totalHouseholdCount: 120, version: 2,
      documentEvidence: { note: '원문 확인', citations: [{ field: 'totalHouseholdCount', page: 1, quote: '총 120세대' }] } }),
  }])
  render(<ChangeHistory resource="complexes" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  const changes = screen.getByRole('table', { name: '수정한 항목' })
  expect(changes).toHaveTextContent('전체 세대수')
  expect(changes).toHaveTextContent('80')
  expect(changes).toHaveTextContent('120')
  expect(changes).not.toHaveTextContent('같은 이름')
  expect(within(changes).getAllByRole('row')).toHaveLength(2)
  const evidence = screen.getByRole('table', { name: '확인한 PDF 근거' })
  expect(evidence).toHaveTextContent('원문 확인')
  expect(evidence).toHaveTextContent('총 120세대')
  expect(evidence).not.toHaveTextContent('citations[0]')
  expect(screen.getByText('전체 기록 보기').closest('details')).not.toHaveAttribute('open')
})

it('객체가 아닌 저장 이력도 값을 그대로 표시한다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 1, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: '기존 이력 텍스트', afterValue: 'null',
  }])
  render(<ChangeHistory resource="complexes" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  fireEvent.click(screen.getByText('전체 기록 보기'))
  expect(screen.getByRole('table', { name: '변경 전' })).toHaveTextContent('기존 이력 텍스트')
  expect(screen.getByRole('table', { name: '변경 후' })).toHaveTextContent('값 없음 (null)')
})

it('공급정보 일괄 보정 이력은 원천 전체 대신 바뀐 값과 공식 근거를 먼저 보여준다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 4, action: 'CORRECT_SUPPLY', actor: '운영자', occurredAt: '2026-10-19T00:00:00Z',
    beforeValue: JSON.stringify({ sheet: sampleSheet() }),
    afterValue: JSON.stringify({ sheet: setMembersCount(sampleSheet(), ['cell:1'], 'RESERVE', null), reason: '모집수 미확정', sourceUrl: 'https://example.com/notice.pdf', sourcePage: '3쪽', operationId: '작업번호', sources: [{ raw: '긴 원천 자료' }] }),
  }])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /공급정보 일괄 보정 · 운영자/ }))
  const record = screen.getByRole('region', { name: '저장한 공급정보 보정' })
  expect(within(record).getByRole('heading', { name: '저장한 변경 1개' })).toBeVisible()
  expect(record).toHaveTextContent('모집수 미확정')
  expect(within(record).getByRole('link', { name: newWindowName('공식 근거') })).toHaveAttribute('href', 'https://example.com/notice.pdf')
  expect(within(record).getByRole('table', { name: '보정 작업' })).not.toBeVisible()
})

it('PDF 보정 이력은 한 건에 주택형 표기·접수처·일정 변경을 읽을 수 있게 보여준다', async () => {
  const event = { id: 82, complexName: null, data: { scheduleType: 'APPLICATION', name: '접수', startAt: '2026-10-28T00:00:00', endAt: '2026-10-30T00:00:00' } }
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 5, action: 'CORRECT_FROM_PDF', actor: '운영자', occurredAt: '2026-10-22T00:00:00Z',
    beforeValue: JSON.stringify({ sheet: sampleSheet(), detail: { data: { receptionPlace: { method: 'VISIT', contact: null } } }, events: [event] }),
    afterValue: JSON.stringify({ sheet: updateHousingType(sampleSheet(), 'row:1', { name: '46A(신혼)' }), reason: '공고문 PDF와 대조', sourceUrl: 'https://example.com/notice', operationId: '작업번호', sources: [],
      detail: { data: { receptionPlace: { method: 'VISIT', contact: '1600-1004' } } },
      events: [{ ...event, data: { ...event.data, name: '현장 신청접수', startAt: '2026-10-28T09:00:00' } }] }),
  }])
  render(<ChangeHistory resource="announcements" id="47" version={3} />)
  fireEvent.click(await screen.findByRole('button', { name: /PDF로 공고 보정 · 운영자/ }))
  const supply = screen.getByRole('region', { name: '저장한 공급정보 보정' })
  expect(within(supply).getByRole('row', { name: '두꺼비 · 46A(신혼) 주택형 표기 46A 46A(신혼)' })).toBeInTheDocument()
  const other = screen.getByRole('region', { name: '저장한 기본정보·일정 보정' })
  expect(within(other).getByRole('heading', { name: '기본정보·접수처·일정 3개' })).toBeVisible()
  // 접수처를 한 곳만 저장하던 때의 이력은 접수처 1로 읽는다.
  expect(within(other).getByRole('row', { name: /접수처 1 연락처 .* 1600-1004/ })).toBeInTheDocument()
  expect(within(other).getByRole('row', { name: '일정 #82 일정명 접수 현장 신청접수' })).toBeInTheDocument()
})

it('PDF 보정 이력은 공급표 변경이 없으면 빈 표를 두지 않고 새 일정의 이전 값은 없음으로 보여준다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 6, action: 'CORRECT_FROM_PDF', actor: '운영자', occurredAt: '2026-10-22T00:00:00Z',
    beforeValue: JSON.stringify({ sheet: sampleSheet(), detail: { data: {} }, events: [] }),
    afterValue: JSON.stringify({ sheet: sampleSheet(), reason: '공고문 PDF와 대조', sources: [], detail: { data: {} },
      events: [{ id: 258, complexName: null, data: { scheduleType: 'DOCUMENT_SUBMISSION', name: '현장 신청 시 서류제출', startAt: '2026-10-21T10:00:00', endAt: '2026-10-22T16:00:00' } }] }),
  }])
  render(<ChangeHistory resource="announcements" id="29" version={4} />)
  fireEvent.click(await screen.findByRole('button', { name: /PDF로 공고 보정 · 운영자/ }))
  const supply = screen.getByRole('region', { name: '저장한 공급정보 보정' })
  expect(within(supply).getByRole('heading', { name: '공급표 변경 없음' })).toBeVisible()
  expect(within(supply).queryByRole('region', { name: '변경 전후 비교' })).not.toBeInTheDocument()
  expect(screen.getByRole('row', { name: '일정 #258 (추가) 일정 유형 없음 서류 제출' })).toBeInTheDocument()
})

it('PDF 보정 이력은 접수처 목록을 순서대로 비교해 추가한 접수처를 따로 보여준다', async () => {
  const online = { name: 'LH 청약플러스', method: 'ONLINE', address: null, contact: null, url: null, guidance: null }
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 7, action: 'CORRECT_FROM_PDF', actor: '운영자', occurredAt: '2026-11-01T00:00:00Z',
    beforeValue: JSON.stringify({ sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, detail: { data: { receptionPlaces: [online] } }, events: [] }),
    afterValue: JSON.stringify({ sheet: { housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] }, reason: '공고문 PDF와 대조',
      detail: { data: { receptionPlaces: [online, { ...online, name: '두꺼비 주거복지지사', method: 'VISIT', guidance: '인터넷 취약계층만 현장 접수' }] } }, events: [] }),
  }])
  render(<ChangeHistory resource="announcements" id="47" version={3} />)
  fireEvent.click(await screen.findByRole('button', { name: /PDF로 공고 보정 · 운영자/ }))
  const other = screen.getByRole('region', { name: '저장한 기본정보·일정 보정' })
  expect(within(other).getByRole('row', { name: /^접수처 2 \(추가\) 접수처명 .*두꺼비 주거복지지사$/ })).toBeInTheDocument()
  expect(within(other).queryByRole('row', { name: /^접수처 1 / })).not.toBeInTheDocument()
})

it('이전 JSON 갱신 이력도 변수명 대신 화면 이름으로 바뀐 값만 보여 주고, 공급표 이전 공급행 기록은 저장값을 펼쳐 둔다', async () => {
  const previous = { id: 164, key: 'row:164', complexName: '사천벌리1', typeName: '37.1300' }
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 2, action: 'UPDATE_FROM_JSON', actor: 'root', occurredAt: '2026-10-22T00:00:00Z',
    beforeValue: JSON.stringify({ rows: [previous], detail: { summary: { modified: false }, data: { version: 1, receptionPlace: { name: '행정복지센터', contact: null } } }, events: [] }),
    afterValue: JSON.stringify({ rows: [{ ...previous, typeName: '26', protectedValues: true }], reason: 'PDF 대조', sourceUrl: 'https://example.com/notice', operationId: '작업', sources: [],
      detail: { summary: { modified: true }, data: { version: 3, receptionPlace: { name: '주민센터', contact: '1600-1004' } } }, events: [] }),
  }])
  render(<ChangeHistory resource="announcements" id="47" version={3} />)
  fireEvent.click(await screen.findByRole('button', { name: /JSON으로 공고 갱신 · root/ }))
  const other = screen.getByRole('region', { name: '저장한 기본정보·일정 보정' })
  expect(within(other).getAllByRole('row').slice(1).map(row => row.textContent)).toEqual(['접수처 1접수처명행정복지센터주민센터', '접수처 1연락처미확인1600-1004'])
  const supply = screen.getByRole('region', { name: '저장한 공급정보 보정' })
  expect(supply).toHaveTextContent('공급표 이전 형식(공급행)으로 저장한 기록이라 바뀐 값만 골라 보여 주지 못합니다.')
  expect(within(supply).getByRole('table', { name: '변경 후 공급행' })).toHaveTextContent('26')
  expect(screen.queryByText(/detail\.summary/)).not.toBeInTheDocument()
})

it('공고 수정 이력은 접수처 목록을 몇 번째 접수처인지와 함께 바뀐 칸만 보여준다', async () => {
  const online = { name: 'LH 청약플러스', method: 'ONLINE', address: null, contact: null, url: null, guidance: null }
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 3, action: 'UPDATE', actor: '운영자', occurredAt: '2026-11-01T00:00:00Z',
    beforeValue: JSON.stringify({ version: 1, receptionPlaces: [online] }),
    afterValue: JSON.stringify({ version: 2, receptionPlaces: [online, { name: '두꺼비 주거복지지사', method: 'VISIT', address: null, contact: null, url: null, guidance: '인터넷 취약계층만 현장 접수' }] }),
  }])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  const rows = within(screen.getByRole('table', { name: '수정한 항목' })).getAllByRole('row').slice(1).map(row => row.textContent)
  expect(rows).toContain('접수처 2 · 접수처명기록 없음두꺼비 주거복지지사')
  expect(rows).toContain('접수처 2 · 접수 방식기록 없음방문 (VISIT)')
  expect(rows).toContain('접수처 2 · 안내기록 없음인터넷 취약계층만 현장 접수')
  expect(rows.some(row => row?.startsWith('접수처 1'))).toBe(false)
})

it.each([
  ['하나를 뺌', ['a', 'b', 'c'], ['b', 'c'], ['숨긴 평면도a기록 없음']],
  ['앞에 하나를 더함', ['b'], ['a', 'b'], ['숨긴 평면도기록 없음a']],
  ['처음 더함', [], ['a'], ['숨긴 평면도기록 없음a']],
  ['하나를 바꿈', ['a', 'b'], ['b', 'c'], ['숨긴 평면도a기록 없음', '숨긴 평면도기록 없음c']],
])('단순 값 목록의 이력은 칸 순서가 아니라 빠진 값과 더한 값만 보여 준다: %s', async (_, before, after, expected) => {
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 1, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: JSON.stringify({ hiddenFloorPlanImageUrls: before }), afterValue: JSON.stringify({ hiddenFloorPlanImageUrls: after }) }])
  render(<ChangeHistory resource="complexes" id="566" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  expect(within(screen.getByRole('table', { name: '수정한 항목' })).getAllByRole('row').slice(1).map(row => row.textContent)).toEqual(expected)
})

it('주택목록을 저장하면서 공개한 이력은 공개 여부가 바뀐 것을 보여 준다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{ id: 1, action: 'REPLACE_HOMES', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
    beforeValue: JSON.stringify({ published: false }), afterValue: JSON.stringify({ published: true }) }])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /· 운영자/ }))
  expect(within(screen.getByRole('table', { name: '수정한 항목' })).getAllByRole('row').slice(1).map(row => row.textContent)).toEqual(['공개 여부비공개공개'])
})

it('이전 한 곳짜리 접수처 이력은 접수처 1로 읽고, 새 목록 이력과 같은 칸으로 비교한다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([
    { id: 2, action: 'UPDATE', actor: '운영자', occurredAt: '2026-10-01T00:00:00Z',
      beforeValue: JSON.stringify({ receptionPlace: { name: '행정복지센터', method: 'VISIT', contact: null } }),
      afterValue: JSON.stringify({ receptionPlace: { name: '주민센터', method: 'VISIT', contact: '1600-1004' } }) },
    { id: 1, action: 'UPDATE', actor: '관리자', occurredAt: '2026-09-01T00:00:00Z',
      beforeValue: JSON.stringify({ receptionPlace: { name: '주민센터', method: 'VISIT' } }),
      afterValue: JSON.stringify({ receptionPlaces: [{ name: '주민센터', method: 'ONLINE' }] }) },
  ])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /정보 수정 · 운영자/ }))
  expect(within(screen.getByRole('table', { name: '수정한 항목' })).getAllByRole('row').slice(1).map(row => row.textContent))
    .toEqual(['접수처 1 · 접수처명행정복지센터주민센터', '접수처 1 · 연락처값 없음 (null)1600-1004'])
  fireEvent.click(screen.getByRole('button', { name: /정보 수정 · 운영자 .* 닫기/ }))
  fireEvent.click(screen.getByRole('button', { name: /정보 수정 · 관리자/ }))
  expect(within(screen.getByRole('table', { name: '수정한 항목' })).getAllByRole('row').slice(1).map(row => row.textContent))
    .toEqual(['접수처 1 · 접수 방식방문 (VISIT)온라인 (ONLINE)'])
})

it('PDF와 같음을 확인한 이력은 바뀐 값 없이 확인했다는 것만 보인다', async () => {
  vi.mocked(getManagementHistory).mockResolvedValue([{
    id: 3, action: 'CONFIRM_FROM_PDF', actor: '운영자', occurredAt: '2026-11-09T00:00:00Z',
    beforeValue: JSON.stringify({ detail: { data: { name: '평택송화' } } }),
    afterValue: JSON.stringify({ unchanged: true, reason: '공고문 대조', sourceUrl: 'https://example.com/notice.pdf' }),
  }])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  fireEvent.click(await screen.findByRole('button', { name: /PDF와 같음 확인\(변경 없음\) · 운영자/ }))
  expect(screen.getByText('PDF와 지금 값이 같아 값은 바꾸지 않고 공고문으로 확인한 것으로 남겼습니다.')).toBeVisible()
  expect(screen.queryByRole('table', { name: '수정한 항목' })).not.toBeInTheDocument()
})

it('처리자를 사람이 읽는 말로 바꾸고 그 밖의 값은 그대로 보여 준다', async () => {
  const row = (id: number, actor: string) => ({ id, action: 'UPDATE', actor, occurredAt: '2026-10-01T00:00:00Z', beforeValue: '{}', afterValue: '{}' })
  vi.mocked(getManagementHistory).mockResolvedValue([row(1, 'pdf-publication-agent'), row(2, 'system'), row(3, '12'), row(4, '운영자')])
  render(<ChangeHistory resource="announcements" id="7" version={2} />)
  const cells = (await screen.findAllByRole('row')).slice(1).map(tr => within(tr).getAllByRole('cell')[0].textContent)
  expect(cells).toEqual(['자동 보정', '시스템', '관리자 (회원 12)', '운영자'])
  expect(screen.getByRole('button', { name: /정보 수정 · 관리자 \(회원 12\) · .* 상세 보기/ })).toBeVisible()
})
