import { afterEach, expect, it, vi } from 'vitest'
import { findComplexFloorPlans } from './complexFloorPlans.ts'
import { PublicHousingContractError } from './publicHousingContract.ts'

const PLAN = {
  typeName: '26A', exclusiveArea: null, imageUrl: 'https://apply.lh.or.kr/26A.jpg', perspectiveImageUrl: null, housingTypeIds: [101, 102],
  source: { agency: 'LH', kind: 'ANNOUNCEMENT', name: '입주자 모집공고', publishedDate: '2026-11-12', url: 'https://apply.lh.or.kr/notice' },
}

afterEach(() => vi.unstubAllGlobals())

function respond(floorPlans: readonly unknown[]) {
  const request = vi.fn(async () => new Response(JSON.stringify({ data: { complexId: 7, floorPlans } })))
  vi.stubGlobal('fetch', request)
  return request
}

const find = () => findComplexFloorPlans('7', new AbortController().signal)

it('단지의 평면도를 주택형 ID와 함께 읽는다', async () => {
  const request = respond([PLAN])

  expect(await find()).toEqual([{ ...PLAN, housingTypeIds: ['101', '102'] }])
  expect(String((request.mock.calls as unknown[][])[0]![0])).toMatch(/\/api\/v1\/complexes\/7\/floor-plans$/)
})

it('웹 주소가 아닌 평면도는 빼고, 웹 주소가 아닌 투시도는 없는 것으로 본다', async () => {
  respond([{ ...PLAN, imageUrl: 'javascript:alert(1)' }, { ...PLAN, typeName: '36A', perspectiveImageUrl: 'data:text/html,x' }])

  expect((await find()).map(({ typeName, perspectiveImageUrl }) => [typeName, perspectiveImageUrl])).toEqual([['36A', null]])
})

it('서비스가 직접 내보내는 그림은 사이트 안 경로 그대로 쓴다', async () => {
  respond([{ ...PLAN, exclusiveArea: 59.92, imageUrl: '/floor-plans/lh/a.webp' }, { ...PLAN, imageUrl: '//evil.example/a.webp' }])

  expect((await find()).map(({ exclusiveArea, imageUrl }) => [exclusiveArea, imageUrl])).toEqual([[59.92, '/floor-plans/lh/a.webp']])
})

it('약속과 다른 응답은 평면도가 없는 것으로 넘기지 않는다', async () => {
  respond([{ ...PLAN, housingTypeIds: null }])

  await expect(find()).rejects.toThrow(PublicHousingContractError)
})
