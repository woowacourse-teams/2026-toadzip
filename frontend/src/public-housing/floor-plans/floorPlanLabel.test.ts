import { expect, it } from 'vitest'
import { floorPlanLabel } from './floorPlanLabel.ts'

it.each([
  ['26A', '26A', null],
  ['26A-1형[고령자(주거약자용)]', '26A-1형', '고령자(주거약자용)'],
  ['26A1 (주거약자용)', '26A1', '주거약자용'],
  ['16B 고령자(주거약자)', '16B 고령자', '주거약자'],
  ['16A(주거약자용) (대학생,청년)', '16A(주거약자용) (대학생,청년)', null],
  ['14B(주거약자)_남_우선', '14B(주거약자)_남_우선', null],
  ['46', '46타입', null],
  ['26.85', '26.85㎡', null],
])('%s은 %s와 덧붙인 말 %s로 보인다', (typeName, name, note) => {
  expect(floorPlanLabel({ typeName })).toEqual({ name, note })
})
