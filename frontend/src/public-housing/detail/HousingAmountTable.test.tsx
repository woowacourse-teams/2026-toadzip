import { render } from '@testing-library/react'
import { expect, it } from 'vitest'
import { HousingAreaLabel } from './HousingAmountTable'

it.each([
  ['면적을 모르고 이름이 숫자뿐이면 주택형 이름임을 밝힌다', null, '30', '30타입'],
  ['면적을 몰라도 이름으로 읽히면 그대로 둔다', null, '30A', '30A'],
  ['면적을 알면 면적과 평을 보인다', 30.49, '30', '30.49㎡9.2평'],
  ['면적과 똑같은 이름은 되풀이하지 않는다', 26.37, '26.37', '26.37㎡8.0평'],
  ['면적과 다른 숫자뿐인 이름은 주택형 이름임을 밝힌다', 30.48, '31', '30.48㎡9.2평 · 31타입'],
])('%s', (_, area, type, expected) => {
  expect(render(<HousingAreaLabel area={area} type={type} />).container.textContent).toBe(expected)
})
