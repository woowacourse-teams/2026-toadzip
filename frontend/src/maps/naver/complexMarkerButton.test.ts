import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createComplexMarkerButton, markerWidth, openMarkerCard, placeMarkerPreview, reservedMarkerWidth, showMarkerMembers } from './complexMarkerButton.ts'
import { presentMapComplexMarker } from '../mapMarkerPresentation.ts'
import type { MapComplex } from '../../housing/publicHousing.ts'

function marker(applicationStatus: string | null = null, rentalType = 'HAPPY_HOUSING', maximums: { depositMax?: number, monthlyRentMax?: number } = {}) {
  const raw = {
    complexId: 17, name: '서울가람 행복주택', latitude: 37.5, longitude: 127,
    agency: { code: 'LH', name: '한국토지주택공사' }, rentalType,
    exclusiveAreaMin: 36.12, exclusiveAreaMax: 44.87,
    depositMin: 24000000, depositMax: null, monthlyRentMin: 180000, monthlyRentMax: null,
    applicationStatus, ...maximums,
  }
  const complex: MapComplex = { ...raw, complexId: '17', raw }
  return { ...presentMapComplexMarker(complex), id: '17', name: raw.name, latitude: 37.5, longitude: 127 }
}

describe('단지 마커 상세 정보', () => {
  it('기존 임대 정보와 함께 단지 이름과 전용면적을 제공한다', () => {
    const button = createComplexMarkerButton(marker())
    expect(button).toHaveTextContent('서울가람 행복주택')
    expect(button).toHaveTextContent('전용 36.12 ~ 44.87㎡')
    expect(button.querySelector('.housing-map-marker__box')).toHaveTextContent(/^LH 행복2.4천 \/18만$/)
    const card = button.querySelector('.housing-map-marker__card')
    expect(card).toHaveTextContent('LH · 행복주택')
    expect(card).toHaveTextContent('보증금2,400만원부터')
    expect(card).toHaveTextContent('월세180,000원부터')
    // 같은 내용을 접근성 이름이 이미 읽는다.
    expect(card).toHaveAttribute('aria-hidden', 'true')
    expect(button).toHaveAccessibleName(/전용면적 36.12 ~ 44.87㎡/)
  })

  it('모든 주택형의 금액이 같으면 부터나 최소를 붙이지 않는다', () => {
    const button = createComplexMarkerButton(marker(null, 'HAPPY_HOUSING', { depositMax: 24000000, monthlyRentMax: 200000 }))
    const card = button.querySelector('.housing-map-marker__card')
    expect(card).toHaveTextContent(/보증금2,400만원월세180,000원부터/)
    expect(button).toHaveAccessibleName(expect.stringContaining('보증금 2,400만원, 월세 최소 180,000원'))
  })

  it.each([['BEFORE_APPLICATION', '공고중'], ['APPLYING', '접수중']])(
    '%s인 단지는 상자와 카드에 %s을 표시한다', (status, label) => {
      const button = createComplexMarkerButton(marker(status))
      expect(button.querySelector('.housing-map-marker__box')).toHaveTextContent(`${label} · LH 행복`)
      expect(button.querySelector('.housing-map-marker__card')).toHaveTextContent(label)
      expect(button).toHaveAccessibleName(expect.stringContaining(label))
    },
  )

  it.each([null, 'CLOSED', 'CANCELLED', 'CONDITIONAL', 'UNKNOWN'])(
    '%s 상태에는 공고중·접수중 배지를 표시하지 않는다', status => {
      const button = createComplexMarkerButton(marker(status))
      expect(button).not.toHaveTextContent(/공고중|접수중/)
    },
  )

  it('장기전세는 월세가 없어 보증금만 보이고 읽는다', () => {
    const button = createComplexMarkerButton(marker(null, 'LONG_TERM_JEONSE'))
    expect(button.querySelector('.housing-map-marker__box')).toHaveTextContent(/^LH 전세2.4천$/)
    expect(button).not.toHaveTextContent('월세')
    expect(button).toHaveAccessibleName(expect.not.stringContaining('월세'))
  })
})

describe('묶음 상자', () => {
  const amount = (digits: string, unit: '만' | '천' | '억') => ({ digits, unit, exactLabel: `${digits}${unit}` })
  const member = (name: string, applicationStatus: string | null, deposit: ReturnType<typeof amount> | null) =>
    ({ ...marker(applicationStatus), id: name, name, deposit })
  function bundle(members: readonly ReturnType<typeof member>[]) {
    const button = createComplexMarkerButton(members[0])
    showMarkerMembers(button, members)
    openMarkerCard(button, members)
    return {
      box: [...button.querySelector('.housing-map-marker__box')!.children].map(({ textContent }) => textContent),
      card: [...button.querySelectorAll('.housing-map-marker__row')].map(({ textContent }) => textContent),
      name: button.getAttribute('aria-label'),
    }
  }

  it('모집하지 않는 단지끼리는 수와 가장 낮은 보증금을 적는다', () => {
    const { box, name } = bundle([member('가', null, amount('1.2', '억')), member('나', null, amount('6,825', '만')), member('다', null, null)])
    expect(box).toEqual(['단지 3곳', '6,825만~'])
    expect(name).toBe('단지 3곳, 보증금 6,825만부터, 확대해서 보기')
  })

  it('모집하는 단지가 섞이면 접수중을 앞세우고 접수중인 단지의 최저 보증금만 적는다', () => {
    const { box, name } = bundle([member('가', 'APPLYING', amount('1.5', '억')),
      member('나', 'BEFORE_APPLICATION', amount('1.2', '억')), member('다', null, amount('2', '천'))])
    expect(box).toEqual(['접수중 1곳 외 2곳', '1.5억~'])
    expect(name).toBe('단지 3곳, 접수중 1곳, 공고중 1곳, 접수중 보증금 1.5억부터, 확대해서 보기')
  })

  it('모두 같은 모집 상태이면 나머지를 적지 않는다', () => {
    expect(bundle([member('가', 'BEFORE_APPLICATION', amount('2', '천')), member('나', 'BEFORE_APPLICATION', amount('3', '천'))]).box)
      .toEqual(['공고중 2곳', '2천~'])
  })

  it('모집하는 단지의 금액을 모르면 다른 단지 금액이나 0으로 채우지 않는다', () => {
    const { box, name } = bundle([member('가', 'APPLYING', null), member('나', null, amount('2', '천'))])
    expect(box).toEqual(['접수중 1곳 외 1곳', '금액 공고문 확인'])
    expect(name).toBe('단지 2곳, 접수중 1곳, 접수중 보증금 공고문 확인, 확대해서 보기')
    // 모집하지 않는 단지는 확인할 공고문이 없다.
    const unknown = (name: string) => ({ ...member(name, null, null), monthlyRent: null })
    expect(bundle([unknown('가'), unknown('나')])).toEqual({
      box: ['단지 2곳', '금액 정보 없음'], card: ['행복 가정보 없음', '행복 나정보 없음'], name: '단지 2곳, 보증금 정보 없음, 확대해서 보기',
    })
  })

  it.each([[12, '접수중 1곳 외 12곳'], [120, '접수중 1곳 외']])('나머지가 %i곳이면 머리글은 "%s"이고 미리 잡아 둔 폭을 지킨다', (count, header) => {
    const lead = member('가', 'APPLYING', amount('2', '천'))
    const members = [lead, ...Array.from({ length: count }, (_, index) => member(`${index}`, null, amount('1', '천')))]
    expect(bundle(members).box).toEqual([header, '2천~'])
    expect(markerWidth(members)).toBeLessThanOrEqual(reservedMarkerWidth(lead))
  })

  it('카드에는 모집하는 단지, 보증금이 낮은 단지부터 다섯 곳을 적고 나머지는 수로 줄인다', () => {
    const { card } = bundle([member('모집', 'APPLYING', amount('3', '억')), member('비쌈', null, amount('2', '억')), member('모름', null, null),
      member('쌈', null, amount('900', '만')), member('중간', null, amount('5', '천')), member('다음', null, amount('6', '천')), member('더', null, amount('7', '천'))])
    expect(card).toEqual(['행복 모집3억 /18만', '행복 쌈900만 /18만', '행복 중간5천 /18만', '행복 다음6천 /18만', '행복 더7천 /18만', '외 2곳'])
  })

  it.each([['APPLYING', '1'], [null, '1'], [null, null], ['BEFORE_APPLICATION', null]] as const)(
    '%s, 보증금 %s천인 단지는 묶이기 전후 모두 미리 잡아 둔 폭을 넘지 않는다', (status, digits) => {
      const lead = member('가', status, digits === null ? null : amount(digits, '천'))
      const others = Array.from({ length: 120 }, (_, index) => member(`${index}`, null, amount('9,999', '만')))
      expect(markerWidth([lead])).toBeLessThanOrEqual(reservedMarkerWidth(lead))
      expect(markerWidth([lead, ...others])).toBeLessThanOrEqual(reservedMarkerWidth(lead))
    })
})

describe('호버 카드 위치', () => {
  const rect = (left: number, top: number, width: number, height: number) => ({
    left, top, width, height, right: left + width, bottom: top + height, x: left, y: top, toJSON: () => ({}),
  })
  function place(left: number, top: number, { surroundings = '<section class="housing-results" aria-hidden="false" data-rect="0 0 300 800"></section>', outside = '', width = 1000, height = 800 } = {}) {
    document.body.innerHTML = `<div class="housing-explorer">${surroundings}<div class="map-surface"></div></div>${outside}`
    for (const element of document.querySelectorAll<HTMLElement>('[data-rect]')) {
      const [x, y, w, h] = element.dataset.rect!.split(' ').map(Number)
      element.getBoundingClientRect = () => rect(x, y, w, h)
    }
    const button = createComplexMarkerButton(marker())
    document.querySelector('.map-surface')!.append(button)
    document.querySelector('.map-surface')!.getBoundingClientRect = () => rect(0, 0, width, height)
    button.getBoundingClientRect = () => rect(left, top, 80, 55)
    Object.defineProperty(button.querySelector('.housing-map-marker__card'), 'offsetHeight', { value: 180 })
    placeMarkerPreview(button)
    const shift = Number.parseFloat(button.style.getPropertyValue('--marker-card-shift'))
    const cardTop = top + Number.parseFloat(button.style.getPropertyValue('--marker-card-top'))
    return { shift: `${shift}px`, side: button.dataset.cardSide, right: left + 40 + shift + 116, top: cardTop, bottom: cardTop + 180 }
  }
  it('자리가 넉넉하면 마커 위 가운데에 연다', () => {
    expect(place(600, 400)).toMatchObject({ shift: '0px', side: 'above', bottom: 449 })
  })
  it('목록 패널과 지도 오른쪽 끝에 가리지 않게 옆으로 민다', () => {
    expect(place(310, 400).shift).toBe('74px')
    expect(place(910, 400).shift).toBe('-74px')
  })
  it('위쪽이 좁으면 아래에 연다', () => {
    expect(place(600, 60)).toMatchObject({ side: 'below', top: 123 })
  })

  it('PC에서는 왼쪽 아래 작은 의견 요청 때문에 카드를 밀지 않는다', () => {
    expect(place(600, 700, { outside: '<aside data-map-bottom-card data-rect="82 602 225 102"></aside>' })).toMatchObject({ side: 'above', bottom: 749 })
  })

  describe('모바일 지도 위에 떠 있는 것들', () => {
    beforeEach(() => vi.stubGlobal('matchMedia', () => ({ matches: true })))
    afterEach(() => vi.unstubAllGlobals())
    // PC용 필터 줄은 모바일에서도 문서에 남아 있고 크기만 0이다.
    const filters = '<div class="housing-map-filter"><div role="toolbar" data-rect="0 0 0 0"></div><div role="toolbar" data-rect="10 70 355 53"></div></div>'
    const recruiting = (top: number, width: number) => `<button data-map-bottom-card data-rect="12 ${top} ${width - 24} 76"></button>`

    it('필터 줄에 가릴 만큼 위가 좁으면 아래에 연다', () => {
      expect(place(150, 200, { surroundings: filters, width: 375, height: 728 })).toMatchObject({ side: 'below', top: 263 })
    })
    it('현재 위치·확대·축소 버튼과 높이가 겹칠 때만 버튼 왼쪽으로 비킨다', () => {
      const surroundings = `${filters}<div data-current-location-control data-rect="315 258 48 49"></div><div data-map-zoom-controls data-rect="315 307 48 99"></div>`
      expect(place(270, 420, { surroundings, width: 375, height: 728 }).right).toBeLessThanOrEqual(315 - 8)
      expect(place(270, 640, { surroundings, width: 375, height: 728 }).right).toBe(375 - 8)
    })
    it('지도 화면 밖에 그려지는 의견 요청도 피해 그 위에 연다', () => {
      const outside = '<aside data-map-bottom-card data-rect="12 622 351 102"></aside>'
      expect(place(150, 600, { surroundings: filters, outside, width: 375, height: 728 }).bottom).toBeLessThanOrEqual(622)
    })
    it('낮은 화면에서 옆으로 비킬 자리가 없으면 가로로 놓인 버튼과 아래 카드 사이에 연다', () => {
      const surroundings = `${filters}<div data-current-location-control data-rect="160 124 49 48"></div><div data-map-zoom-controls data-rect="209 124 99 48"></div>${recruiting(396, 320)}`
      for (const markerTop of [140, 230, 270, 380]) {
        const card = place(60, markerTop, { surroundings, width: 320, height: 484 })
        expect(card.top).toBeGreaterThanOrEqual(172)
        expect(card.bottom).toBeLessThanOrEqual(396)
      }
    })
  })
})
