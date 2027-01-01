import { expect, it } from 'vitest'
import { hasOtherLetters } from './unitLetters.ts'

it.each([
  ['26B', '26A', true],
  ['59B1S', '59B1', true],
  ['26B-1형[고령자(주거약자용)]', '26A', true],
  ['26a', '26A', false],
  ['059.9100A', '59A', false],
  ['22A1', '22A-1', false],
  ['46A,B형', '46B', false],
  ['21A/21C형', '21C', false],
  ['46A·B', '46C', true],
  ['55C', '55A1 · 55C(주거약자)', false],
  ['26B', '26A, 26B', false],
  ['26C', '26A, 26B', true],
  ['26', '26A', false],
  ['36.4000', '26A', false],
  ['청년', '26A', false],
])('평면도 %s와 공고의 %s는 형 글자가 다른지: %s', (plan, notice, expected) => {
  expect(hasOtherLetters(plan, notice)).toBe(expected)
  expect(hasOtherLetters(notice, plan)).toBe(expected)
})
