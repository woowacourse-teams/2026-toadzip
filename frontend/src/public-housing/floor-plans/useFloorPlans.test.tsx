import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import type { FindComplexFloorPlans } from '../../housing/complexFloorPlans.ts'
import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'
import { ComplexFloorPlansContext, createComplexFloorPlanStore } from './ComplexFloorPlansContext.ts'
import { floorPlan } from './floorPlanTestSupport.ts'
import { useFloorPlans } from './useFloorPlans.tsx'

const TYPES = [{ housingTypeId: '2', exclusiveArea: 36.1 }, { housingTypeId: '1', exclusiveArea: 26.2 }, { housingTypeId: '3', exclusiveArea: 44.5 }]

interface View {
  readonly belongs?: (plan: ComplexFloorPlan) => boolean
  readonly target?: string
}

function Complex({ complexId, view }: { readonly complexId: string | null, readonly view: View }) {
  const floorPlans = useFloorPlans({ complexId, complexName: '가람마을', housingTypes: TYPES, ...view })
  return <>
    {floorPlans.open && <button onClick={floorPlans.open}>평면도 보기</button>}
    {TYPES.map(({ housingTypeId }) => {
      const ofType = floorPlans.ofType(housingTypeId)
      return ofType && <button key={housingTypeId} onClick={ofType.open}>주택형 {housingTypeId} {ofType.count}장</button>
    })}
    {floorPlans.retry && <button onClick={floorPlans.retry}>{floorPlans.retrying ? '확인 중' : '다시 확인'}</button>}
    {floorPlans.viewer}
  </>
}

function show(find: FindComplexFloorPlans, complexId: string | null = '7', view: View = {}) {
  const store = createComplexFloorPlanStore(find)
  const ui = (id: string | null) => <ComplexFloorPlansContext value={store}><Complex complexId={id} view={view} /></ComplexFloorPlansContext>
  const { rerender } = render(ui(complexId))
  return (id: string | null) => rerender(ui(id))
}

const plans = [floorPlan('26A', { housingTypeIds: ['1'] }), floorPlan('36A', { housingTypeIds: ['2'] })]
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))

it('화면에서 먼저 보이는 주택형의 평면도를 열고, 주택형에서 열면 그 평면도를 연다', async () => {
  show(async () => plans)
  await screen.findByRole('button', { name: '평면도 보기' })

  press('평면도 보기')
  expect(screen.getByRole('dialog', { name: '36A 평면도' })).toBeVisible()
  press('평면도 닫기')
  expect(screen.queryByRole('dialog')).toBeNull()

  press('주택형 1 1장')
  expect(screen.getByRole('dialog', { name: '26A 평면도' })).toBeVisible()
  expect(screen.queryByRole('button', { name: /주택형 3/ })).toBeNull()
})

it('고른 신청 대상이 이름에 적힌 평면도를 먼저 연다', async () => {
  const sameType = { housingTypeIds: ['2'] }
  show(async () => [floorPlan('36A 청년', sameType), floorPlan('36A 고령자', sameType), floorPlan('44A')], '7', { target: '고령자' })
  await screen.findByRole('button', { name: '평면도 보기' })

  press('평면도 보기')
  expect(screen.getByRole('dialog', { name: '36A 고령자 평면도' })).toBeVisible()
  press('평면도 닫기')

  press('주택형 2 2장')
  expect(screen.getByRole('dialog', { name: '36A 고령자 평면도' })).toBeVisible()
})

it('이 화면에서 보일 평면도만 창에 두고, 하나도 없으면 단추를 두지 않는다', async () => {
  const belongs = ({ housingTypeIds }: ComplexFloorPlan) => housingTypeIds.includes('1')
  const move = show(async (id) => id === '7' ? plans : [floorPlan('36A', { housingTypeIds: ['2'] })], '7', { belongs })
  await screen.findByRole('button', { name: '평면도 보기' })

  press('평면도 보기')
  expect(screen.getByRole('dialog', { name: '26A 평면도' })).toBeVisible()
  expect(screen.queryByRole('group', { name: '주택형' })).toBeNull()
  press('평면도 닫기')

  move('8')
  await act(async () => {})
  expect(screen.queryByRole('button')).toBeNull()
})

it('어느 주택형과도 이어지지 않은 평면도는 첫 장부터 연다', async () => {
  show(async () => [floorPlan('22평'), floorPlan('25평')])
  await screen.findByRole('button', { name: '평면도 보기' })

  press('평면도 보기')

  expect(screen.getByRole('dialog', { name: '22평 평면도' })).toBeVisible()
})

it('평면도가 없는 단지에는 아무것도 보이지 않는다', async () => {
  const find = vi.fn(async () => [])
  show(find)

  await waitFor(() => expect(find).toHaveBeenCalledOnce())
  await act(async () => {})
  expect(screen.queryByRole('button')).toBeNull()
})

it('한 번 받은 단지는 다시 와도 새로 받지 않고, 다른 단지의 평면도가 섞이지 않는다', async () => {
  const find = vi.fn(async (id: string) => id === '7' ? plans : [])
  const move = show(find)
  await screen.findByRole('button', { name: '평면도 보기' })

  move('8')
  expect(screen.queryByRole('button')).toBeNull()
  await waitFor(() => expect(find).toHaveBeenCalledTimes(2))
  move('7')

  expect(screen.getByRole('button', { name: '평면도 보기' })).toBeVisible()
  expect(find).toHaveBeenCalledTimes(2)
})

it('아직 볼 차례가 아닌 단지는 받지 않다가 차례가 되면 받는다', async () => {
  const find = vi.fn(async () => plans)
  const move = show(find, null)
  expect(find).not.toHaveBeenCalled()

  move('7')

  expect(await screen.findByRole('button', { name: '평면도 보기' })).toBeVisible()
})

it('받지 못하면 다시 확인할 수 있고, 확인하는 동안에도 단추가 남는다', async () => {
  const find = vi.fn<FindComplexFloorPlans>().mockRejectedValueOnce(new Error('연결 끊김')).mockResolvedValue(plans)
  show(find)

  fireEvent.click(await screen.findByRole('button', { name: '다시 확인' }))

  expect(screen.getByRole('button', { name: '확인 중' })).toBeVisible()
  expect(await screen.findByRole('button', { name: '평면도 보기' })).toBeVisible()
  expect(screen.queryByRole('button', { name: /확인/ })).toBeNull()
})
