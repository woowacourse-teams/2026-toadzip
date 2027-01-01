import { describe, expect, it } from 'vitest'
import { formatAge, formatDigitsAsDate, formatDots, formatMonthDay, formatMonths, formatWon, withJosa } from './conditionFormat'

describe('conditionFormat', () => {
  it('formats won in 억·만 units', () => {
    expect(formatWon(254_000_000)).toBe('2억 5,400만 원')
    expect(formatWon(2_564_238)).toBe('256만 4,238원')
    expect(formatWon(38_030_000)).toBe('3,803만 원')
    expect(formatWon(0)).toBe('0원')
  })

  it('reads a number of months as years and months', () => {
    expect([0, 5, 24, 26].map(formatMonths)).toEqual(['0개월', '5개월', '2년', '2년 2개월'])
  })

  it('formats dates with dots and digits while typing', () => {
    expect(formatDots('2026-11-06')).toBe('2026.11.06')
    expect(formatDigitsAsDate('1996')).toBe('1996')
    expect(formatDigitsAsDate('199603')).toBe('1996.03')
    expect(formatDigitsAsDate('19960302')).toBe('1996.03.02')
  })

  it('shows saved timestamps on the Seoul calendar date', () => {
    expect(formatMonthDay('2026-11-08T20:00:00Z')).toBe('11월 9일')
    expect(formatMonthDay('2026-11-08')).toBe('11월 8일')
  })

  it('counts the international age at a reference date', () => {
    expect(formatAge('1996-03-02', '2026-11-06')).toBe('만 30세')
    expect(formatAge('1996-11-07', '2026-11-06')).toBe('만 29세')
  })

  it('picks the particle by the final consonant', () => {
    expect(withJosa('본인 자산', '을/를')).toBe('본인 자산을')
    expect(withJosa('자동차', '이/가')).toBe('자동차가')
    expect(withJosa('청년(소득 있음)', '과/와')).toBe('청년(소득 있음)과')
    expect(withJosa('주거급여수급자', '과/와')).toBe('주거급여수급자와')
  })
})
