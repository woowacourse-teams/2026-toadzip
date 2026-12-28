import { expect, it, vi } from 'vitest'
import { competitionLabel, fetchPastResults, type PastRound } from './pastResults.ts'

const respond = (data: unknown) => vi.fn<typeof fetch>().mockResolvedValue(new Response(JSON.stringify({ data })))
const result = (waitlist?: { rank: string, score?: number }) => ({ unitName: '전북 전주시', announcementDate: '2026-06-25', resultDate: '2026-09-10', recruitCount: 90, applicantCount: 676, waitlist })
const round = (results: readonly unknown[], announcementDate = '2026-06-25') => ({ announcementDate, recruitCount: 90, applicantCount: 676, results })
const fetchUnits = (units: readonly unknown[], districts: readonly unknown[] = []) => fetchPastResults('59', new AbortController().signal, respond({
  program: 'YOUTH', dataDate: '2026-11-10', sourceUrl: 'https://www.data.go.kr/data/15179716/fileData.do', units, districts }))

it('그곳의 지난 모집이 없으면 시·군·구 전체의 모집을, 그것도 없으면 아무것도 두지 않는다', async () => {
  const results = await fetchUnits([
    { unitName: '전북전주시', districtName: '전북특별자치도 전주시', rounds: [round([result()])] },
    { unitName: '김해 새빌', districtName: '경상남도 김해시', rounds: [] },
    { unitName: '양산 새빌', districtName: '경상남도 양산시', rounds: [] },
  ], [{ name: '경상남도 김해시', rounds: [round([result(), result()])] }, { name: '경상남도 양산시', rounds: [] }])

  expect([...results!.units].map(([name, { district }]) => [name, district])).toEqual([['전북전주시', null], ['김해 새빌', '경상남도 김해시']])
})

it('견줄 지난 모집이 하나도 없는 공고는 null이다', async () => {
  expect(await fetchPastResults('1', new AbortController().signal, respond({ program: null, dataDate: null, sourceUrl: 'https://www.data.go.kr', units: [], districts: [] }))).toBeNull()
  expect(await fetchUnits([{ unitName: '새빌', districtName: '경상남도 김해시', rounds: [] }])).toBeNull()
})

it('여러 시·군·구에 걸친 곳은 그곳의 모집을 시·군·구 합계보다 앞세운다', async () => {
  const results = await fetchUnits([
    { unitName: '전주·완주', districtName: '전북특별자치도 전주시', rounds: [] },
    { unitName: '전주·완주', districtName: '전북특별자치도 완주군', rounds: [round([result()])] },
  ], [{ name: '전북특별자치도 전주시', rounds: [round([result(), result()])] }])

  expect(results!.units.get('전주·완주')!.district).toBeNull()
})

it.each([
  ['한 곳의 결과는 순위와 점수를 적는다', [result({ rank: '2순위', score: 0 })], '2순위 0점'],
  ['점수로 가르지 않은 순위는 순위만 적는다', [result({ rank: '1순위' })], '1순위'],
  ['추첨으로 뽑은 모집에는 당첨선이 없다', [result({ rank: '무순위', score: 0 })], null],
  ['뽑힌 사람이 없으면 비운다', [result()], null],
  ['여러 곳을 합친 회차에는 한 곳의 당첨선을 적지 않는다', [result({ rank: '1순위', score: 3 }), result({ rank: '3순위', score: 0 })], null],
])('%s', async (_, results, expected) => {
  const units = await fetchUnits([{ unitName: '전북전주시', districtName: '전북특별자치도 전주시', rounds: [round(results)] }])

  expect(units!.units.get('전북전주시')!.rounds[0]!.waitlistCutline).toBe(expected)
})

it('자리가 남은 회차에는 떨어뜨린 선이 없으므로 당첨선을 두지 않는다', async () => {
  const short = { ...round([result({ rank: '1순위', score: 5 })]), recruitCount: 34, applicantCount: 4 }
  const units = await fetchUnits([{ unitName: '전북김제시', districtName: '전북특별자치도 김제시', rounds: [short] }])

  expect(units!.units.get('전북김제시')!.rounds[0]!.waitlistCutline).toBeNull()
})

it.each([[90, 676, '7.5 대 1'], [5, 5, '1.0 대 1'], [2, 1, '미달'], [3, 0, '미달'], [2, 2468, '1,234.0 대 1'], [0, 4, '-']])('%s명 모집에 %s명이 신청했으면 %s', (recruitCount, applicantCount, label) => {
  expect(competitionLabel({ announcementDate: '2026-06-25', recruitCount, applicantCount, waitlistCutline: null } satisfies PastRound)).toBe(label)
})

it('약속한 모양이 아니면 알 수 없는 값을 보이지 않고 실패한다', async () => {
  await expect(fetchUnits([{ unitName: '전북전주시', districtName: '전북특별자치도 전주시', rounds: [{ ...round([result()]), applicantCount: null }] }])).rejects.toThrow()
})
