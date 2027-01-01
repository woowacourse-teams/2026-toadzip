import { fireEvent, render, screen, within } from '@testing-library/react'
import type { ReactElement } from 'react'
import { expect, it, vi } from 'vitest'
import type { HousingAnnouncementSupplyUnit } from './announcementDetailPresentation.ts'
import { isComparable, PastRecruitmentComparison, PastRecruitmentDisclosure, PastRecruitmentPlaceholder } from './PastRecruitment.tsx'
import type { PastRecruitment, PastResults, PastRound } from './pastResults.ts'

const round = (announcementDate: string, recruitCount: number, applicantCount: number, waitlistCutline: string | null = null): PastRound => ({ announcementDate, recruitCount, applicantCount, waitlistCutline })
const own = (...rounds: PastRound[]): PastRecruitment => ({ district: null, rounds })
const whole = (district: string, ...rounds: PastRound[]): PastRecruitment => ({ district, rounds })
const resultsOf = (units: Readonly<Record<string, PastRecruitment>> = {}): PastResults => ({ programName: '든든전세', dataDate: '2026-11-10', sourceUrl: null, units: new Map(Object.entries(units)) })
const unit = (name: string, recruitmentCount: number | null = 4): HousingAnnouncementSupplyUnit => ({ name, homeCount: 2, recruitmentCount, waitlistOnly: true })
const rows = () => screen.getAllByRole('row').map((row) => [...row.children].map((cell) => cell.textContent))

it('가장 최근 모집을 한 줄로 보이고, 누르면 지난 회차를 표로 펼친다', () => {
  render(<PastRecruitmentDisclosure unitName="전북전주시" results={resultsOf()} recruitment={own(round('2026-06-25', 90, 676, '2순위 3점'), round('2026-03-26', 3, 9), round('2025-06-26', 2, 1))} />)
  const summary = screen.getByRole('button')
  expect(summary).toHaveTextContent('지난 모집 결과2026년 6월 · 모집 90명 · 신청 676명7.5 대 1')
  expect(summary).toHaveAttribute('aria-expanded', 'false')

  fireEvent.click(summary)

  expect(summary).toHaveAttribute('aria-expanded', 'true')
  // 미달이면 떨어뜨린 선이 없는 것이고, 나머지는 자료에 없는 것이다.
  expect(rows()).toEqual([['공고일', '모집', '신청', '경쟁률', '예비 당첨선'], ['26.06.25', '90', '676', '7.5 대 1', '2순위 3점'], ['26.03.26', '3', '9', '3.0 대 1', ''], ['25.06.26', '2', '1', '미달', '없음']])
  expect(screen.getByRole('table', { name: '전북전주시 지난 모집 결과' })).toBeVisible()
})

it('시·군·구를 합친 결과면 펼치기 전부터 전체 값임을 밝히고, 당첨선을 모르면 칸을 두지 않는다', () => {
  render(<PastRecruitmentDisclosure unitName="경남 김해시 (새빌)" results={resultsOf()} recruitment={whole('경상남도 김해시', round('2026-06-11', 126, 103))} />)
  fireEvent.click(screen.getByRole('button', { name: /^김해시 전체 지난 모집/ }))

  expect(screen.getByText('해당 모집단위의 지난 결과가 없어 김해시 전체 든든전세 결과를 표시해요.')).toBeVisible()
  expect(rows()[0]).toEqual(['공고일', '모집', '신청', '경쟁률'])
})

it('모집단위를 빠짐없이 경쟁률이 낮은 순서로 견주고, 누르면 그곳을 고른다', () => {
  const onChoose = vi.fn()
  const results = resultsOf({
    전주시: own(round('2026-06-25', 90, 676, '2순위 3점')), 완주군: own(round('2026-06-25', 10, 16)),
    블루: own(round('2026-06-25', 15, 11)), 경보: own(round('2026-06-25', 33, 22)), 새빌: whole('경상남도 양산시', round('2026-08-13', 156, 180)),
  })
  render(<PastRecruitmentComparison units={[unit('전주시', 82), unit('처음', null), unit('완주군'), unit('새빌', 69), unit('블루'), unit('경보')]} results={results} onChoose={onChoose} />)

  const choices = within(screen.getByRole('list', { name: '모집단위별 지난 경쟁률 낮은 순' })).getAllByRole('button')
  expect(choices.map(({ textContent }) => textContent)).toEqual([
    '경보이번 예비 4명 지난 모집 33명 · 신청 22명 미달',
    '블루이번 예비 4명 지난 모집 15명 · 신청 11명 미달',
    '새빌이번 예비 69명 지난 양산시 전체 모집 156명 · 신청 180명 1.2 대 1',
    '완주군이번 예비 4명 지난 모집 10명 · 신청 16명 1.6 대 1',
    '전주시이번 예비 82명 지난 모집 90명 · 신청 676명 7.5 대 1예비 2순위 3점',
    '처음지난 결과 없음 ',
  ])
  fireEvent.click(choices[3]!)
  expect(onChoose).toHaveBeenCalledWith('완주군')
})

it('같은 시·군·구 합계뿐이거나 결과가 한 곳뿐이면 견줄 것이 없다', () => {
  const total = whole('경상남도 김해시', round('2026-06-11', 126, 103))
  const units = [unit('가'), unit('나')]
  expect(isComparable(units, resultsOf({ 가: total, 나: total }))).toBe(false)
  expect(isComparable(units, resultsOf({ 가: own(round('2026-06-11', 1, 1)) }))).toBe(false)
  expect(isComparable(units, resultsOf({ 가: total, 나: own(round('2026-06-11', 1, 1)) }))).toBe(true)
})

it('모집단위가 많으면 다섯 곳만 먼저 보인다', () => {
  const names = Array.from({ length: 8 }, (_, index) => `${index + 1}번`)
  render(<PastRecruitmentComparison units={names.map((name) => unit(name))} results={resultsOf(Object.fromEntries(names.map((name, index) => [name, own(round('2026-06-25', 1, index + 1))])))} onChoose={vi.fn()} />)
  expect(screen.getAllByRole('listitem')).toHaveLength(5)
  fireEvent.click(screen.getByRole('button', { name: '3곳 더 보기' }))
  expect(screen.getAllByRole('listitem')).toHaveLength(8)
})

it.each([[6, null], [8, '3곳 더 보기']])('모집단위 %i곳의 결과를 기다리는 자리도 더 보기와 출처 줄까지 결과와 같은 줄로 잡는다', (count, more) => {
  const names = Array.from({ length: count }, (_, index) => `${index + 1}번`)
  const results = resultsOf(Object.fromEntries(names.map((name) => [name, own(round('2026-06-25', 1, 2, '2순위 3점'))])))
  const lines = (ui: ReactElement) => {
    const { container, unmount } = render(ui)
    const found = { items: container.querySelectorAll('li').length, more: screen.queryByText(/더 보기$/)?.textContent ?? null, source: container.querySelector('p')?.textContent.replace(/\d+년 \d+월 \d+일/, '') }
    unmount()
    return found
  }
  const shown = lines(<PastRecruitmentComparison units={names.map((name) => unit(name))} results={results} onChoose={vi.fn()} />)
  expect(shown.more).toBe(more)
  expect(lines(<PastRecruitmentPlaceholder unitCount={count} />)).toEqual(shown)
})
