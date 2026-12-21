import { describe, expect, it } from 'vitest'

import type {
  AnnouncementSearchFilters,
  ComplexSearchFilters,
} from '../../housing/publicHousingRepository.ts'
import {
  parseAnnouncementSearchFilters,
  parseComplexSearchFilters,
  searchFiltersSignature,
  setAnnouncementSearchFilters,
  setComplexSearchFilters,
} from './searchFilterLocation.ts'

const COMPLEX_COMMON_FILTERS = {
  agencyCodes: ['LH', 'GH'],
  applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'],
  recruitmentTypes: ['NEW', 'WAITLIST'],
  regionCode: '11',
  rentalTypes: ['NATIONAL_RENTAL', 'HAPPY_HOUSING'],
} as const satisfies ComplexSearchFilters

const ANNOUNCEMENT_FILTERS = {
  agencyCodes: ['SH', 'ETC'],
  applicationStatuses: ['APPLYING', 'BEFORE_APPLICATION'],
  recruitmentTypes: ['WAITLIST', 'ETC'],
  regionCode: '41135',
  rentalTypes: ['PERMANENT_RENTAL', 'PUBLIC_RENTAL_50Y'],
} as const satisfies AnnouncementSearchFilters

describe('검색 필터 URL namespace', () => {
  it.each(['LATEST', 'LATEST_ASC', 'DEADLINE'] as const)('공고 정렬 %s를 지역 조건과 함께 URL로 복원하고 저장한다', (sort) => {
    const search = new URLSearchParams(`announcementSort=${sort}&announcementRegionCode=11`)
    const filters = parseAnnouncementSearchFilters(search)
    expect(filters).toEqual({ sort, regionCode: '11' })
    const written = setAnnouncementSearchFilters(new URLSearchParams('announcementId=42&mapZoom=14'), filters)
    expect(written.get('announcementSort')).toBe(sort)
    expect(written.get('announcementId')).toBe('42')
    expect(written.get('mapZoom')).toBe('14')
  })

  it('접수마감 탭을 URL로 저장하고 복원하며 다른 탭과 구분한다', () => {
    const filters = parseAnnouncementSearchFilters(new URLSearchParams('announcementTab=closed&announcementRegionCode=11'))
    expect(filters).toEqual({ closed: true, regionCode: '11' })
    expect(setAnnouncementSearchFilters(new URLSearchParams('mapZoom=14'), filters).get('announcementTab')).toBe('closed')
    expect(setAnnouncementSearchFilters(new URLSearchParams('announcementTab=closed'), { regionCode: '11' }).has('announcementTab'))
      .toBe(false)
    expect(searchFiltersSignature(filters)).not.toBe(searchFiltersSignature({ regionCode: '11' }))
    expect(parseAnnouncementSearchFilters(new URLSearchParams('announcementTab=unknown'))).toEqual({})
  })

  it('알 수 없는 공고 정렬은 기본값을 쓰도록 무시한다', () => {
    expect(parseAnnouncementSearchFilters(new URLSearchParams('announcementSort=UNKNOWN'))).toEqual({})
  })

  it('이전 마감 내림차순 주소는 마감임박순으로 복원한다', () => {
    expect(parseAnnouncementSearchFilters(new URLSearchParams('announcementSort=DEADLINE_DESC&announcementRegionCode=11')))
      .toEqual({ sort: 'DEADLINE', regionCode: '11' })
  })

  it.each(['BEFORE_APPLICATION', 'APPLYING'])('이전 단지 %s 단독 URL은 모집중 두 상태로 복원하고 공고 조건을 유지한다', (status) => {
    const search = new URLSearchParams(`complexApplicationStatuses=${status}&complexAgencyCodes=LH&announcementApplicationStatuses=${status}`)
    expect(parseComplexSearchFilters(search)).toEqual({ applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'], agencyCodes: ['LH'] })
    expect(parseAnnouncementSearchFilters(search)).toEqual({ applicationStatuses: [status] })
  })

  it('이전 마감 단지 URL은 숨은 상태 조건을 남기지 않는다', () => {
    expect(parseComplexSearchFilters(new URLSearchParams('complexApplicationStatuses=CLOSED&complexRegionCode=11'))).toEqual({ regionCode: '11' })
  })

  it('단지와 공고 필터를 분리하고 기존 지도와 상세 query를 보존한다', () => {
    const current = new URLSearchParams(
      'mapLat=37.56661&mapLng=126.97839&mapZoom=14.00&complexId=17&announcementId=42',
    )

    const withComplex = setComplexSearchFilters(
      current,
      COMPLEX_COMMON_FILTERS,
    )
    const withBoth = setAnnouncementSearchFilters(
      withComplex,
      ANNOUNCEMENT_FILTERS,
    )

    expect(parseComplexSearchFilters(withBoth)).toEqual(
      COMPLEX_COMMON_FILTERS,
    )
    expect(parseAnnouncementSearchFilters(withBoth)).toEqual(
      ANNOUNCEMENT_FILTERS,
    )
    expect(withBoth.get('mapLat')).toBe('37.56661')
    expect(withBoth.get('mapLng')).toBe('126.97839')
    expect(withBoth.get('mapZoom')).toBe('14.00')
    expect(withBoth.get('complexId')).toBe('17')
    expect(withBoth.get('announcementId')).toBe('42')
    expect(current.toString()).toBe(
      'mapLat=37.56661&mapLng=126.97839&mapZoom=14.00&complexId=17&announcementId=42',
    )
  })

  it('각 enum 배열을 반복 query로 직렬화하고 다시 복원한다', () => {
    const complexSearch = setComplexSearchFilters(
      new URLSearchParams(),
      COMPLEX_COMMON_FILTERS,
    )
    const announcementSearch = setAnnouncementSearchFilters(
      new URLSearchParams(),
      ANNOUNCEMENT_FILTERS,
    )

    expect(complexSearch.getAll('complexRentalTypes')).toEqual([
      'NATIONAL_RENTAL',
      'HAPPY_HOUSING',
    ])
    expect(complexSearch.getAll('complexApplicationStatuses')).toEqual([
      'BEFORE_APPLICATION',
      'APPLYING',
    ])
    expect(complexSearch.getAll('complexAgencyCodes')).toEqual(['LH', 'GH'])
    expect(complexSearch.getAll('complexRecruitmentTypes')).toEqual([
      'NEW',
      'WAITLIST',
    ])
    expect(parseComplexSearchFilters(complexSearch)).toEqual(
      COMPLEX_COMMON_FILTERS,
    )

    expect(announcementSearch.getAll('announcementRentalTypes')).toEqual([
      'PERMANENT_RENTAL',
      'PUBLIC_RENTAL_50Y',
    ])
    expect(
      announcementSearch.getAll('announcementApplicationStatuses'),
    ).toEqual(['APPLYING', 'BEFORE_APPLICATION'])
    expect(announcementSearch.getAll('announcementAgencyCodes')).toEqual([
      'SH',
      'ETC',
    ])
    expect(
      announcementSearch.getAll('announcementRecruitmentTypes'),
    ).toEqual(['WAITLIST', 'ETC'])
    expect(parseAnnouncementSearchFilters(announcementSearch)).toEqual(
      ANNOUNCEMENT_FILTERS,
    )
  })

  it('기존 공고 URL의 마감 상태를 무시하고 나머지 조건은 복원한다', () => {
    const search = new URLSearchParams(
      'announcementApplicationStatuses=CLOSED'
      + '&announcementApplicationStatuses=BEFORE_APPLICATION'
      + '&announcementApplicationStatuses=APPLYING'
      + '&announcementAgencyCodes=LH'
      + '&announcementRegionCode=11'
      + '&complexApplicationStatuses=CLOSED',
    )

    expect(parseAnnouncementSearchFilters(search)).toEqual({
      applicationStatuses: ['BEFORE_APPLICATION', 'APPLYING'],
      agencyCodes: ['LH'],
      regionCode: '11',
    })
    expect(parseComplexSearchFilters(search)).toEqual({})
    expect(parseAnnouncementSearchFilters(
      new URLSearchParams('announcementApplicationStatuses=CLOSED'),
    )).toEqual({})
  })

  it('공고 URL 저장 시 마감만 제외하고 다른 namespace와 query를 보존한다', () => {
    const current = new URLSearchParams(
      'announcementApplicationStatuses=CLOSED'
      + '&complexApplicationStatuses=CLOSED&mapZoom=14.00&announcementId=42',
    )
    const search = setAnnouncementSearchFilters(current, {
      ...ANNOUNCEMENT_FILTERS,
      applicationStatuses: ['CLOSED', 'BEFORE_APPLICATION', 'APPLYING'],
    })

    expect(search.getAll('announcementApplicationStatuses')).toEqual([
      'BEFORE_APPLICATION',
      'APPLYING',
    ])
    expect(search.getAll('announcementAgencyCodes')).toEqual(['SH', 'ETC'])
    expect(search.get('announcementRegionCode')).toBe('41135')
    expect(search.getAll('complexApplicationStatuses')).toEqual(['CLOSED'])
    expect(search.get('mapZoom')).toBe('14.00')
    expect(search.get('announcementId')).toBe('42')
    expect(current.getAll('announcementApplicationStatuses')).toEqual(['CLOSED'])
    expect(setAnnouncementSearchFilters(current, {
      applicationStatuses: ['CLOSED'],
    }).has('announcementApplicationStatuses')).toBe(false)
  })

  it('단지의 금액, 면적과 준공년도 범위를 왕복한다', () => {
    const filters = {
      builtYearFrom: 1987,
      builtYearTo: 2026,
      maxDeposit: 30_000_000,
      maxExclusiveArea: 84.99,
      maxMonthlyRent: 750_000,
      minDeposit: 0,
      minExclusiveArea: 16.5,
      minMonthlyRent: 0,
    } satisfies ComplexSearchFilters

    const search = setComplexSearchFilters(new URLSearchParams(), filters)

    expect(search.get('complexMinDeposit')).toBe('0')
    expect(search.get('complexMaxDeposit')).toBe('30000000')
    expect(search.get('complexMinMonthlyRent')).toBe('0')
    expect(search.get('complexMaxMonthlyRent')).toBe('750000')
    expect(search.get('complexMinExclusiveArea')).toBe('16.5')
    expect(search.get('complexMaxExclusiveArea')).toBe('84.99')
    expect(search.get('complexBuiltYearFrom')).toBe('1987')
    expect(search.get('complexBuiltYearTo')).toBe('2026')
    expect(parseComplexSearchFilters(search)).toEqual(filters)
  })

  it.each([
    ['아주 작은 소수', '0.0000001', 0.0000001],
    ['일반 소수', '36.12', 36.12],
    ['아주 큰 유한수', '1000000000000000000000', 1e21],
  ])(
    '면적의 %s를 지수 표기 없이 직렬화하고 같은 값으로 복원한다',
    (_caseName, queryValue, expectedValue) => {
      const parsed = parseComplexSearchFilters(
        new URLSearchParams(`complexMinExclusiveArea=${queryValue}`),
      )

      expect(parsed).toEqual({ minExclusiveArea: expectedValue })

      const serialized = setComplexSearchFilters(
        new URLSearchParams(),
        parsed,
      )

      expect(serialized.get('complexMinExclusiveArea')).toBe(queryValue)
      expect(parseComplexSearchFilters(serialized)).toEqual(parsed)
    },
  )

  it('잘못된 enum, 지역, 숫자와 연도는 API 필터로 복원하지 않는다', () => {
    const search = new URLSearchParams(
      [
        'complexRegionCode=1A',
        'complexRentalTypes=NATIONAL_RENTAL',
        'complexRentalTypes=UNKNOWN_RENTAL',
        'complexApplicationStatuses=CANCELLED',
        'complexAgencyCodes=INVALID_AGENCY',
        'complexRecruitmentTypes=OLD',
        'complexMinDeposit=-1',
        'complexMaxDeposit=1.5',
        'complexMinMonthlyRent=01',
        'complexMaxMonthlyRent=9007199254740992',
        'complexMinExclusiveArea=NaN',
        'complexMaxExclusiveArea=.5',
        'complexBuiltYearFrom=0',
        'complexBuiltYearTo=10000',
        'announcementRegionCode=1234',
        'announcementRentalTypes=UNKNOWN_RENTAL',
        'announcementApplicationStatuses=CANCELLED',
        'announcementAgencyCodes=INVALID_AGENCY',
        'announcementRecruitmentTypes=OLD',
      ].join('&'),
    )

    expect(parseComplexSearchFilters(search)).toEqual({
      rentalTypes: ['NATIONAL_RENTAL'],
    })
    expect(parseAnnouncementSearchFilters(search)).toEqual({})
  })

  it('합치기 전 공공임대 5·10년 링크는 분양전환 공공임대 하나로 연다', () => {
    const search = new URLSearchParams(
      'complexRentalTypes=PUBLIC_RENTAL_5Y&complexRentalTypes=PUBLIC_RENTAL_10Y&announcementRentalTypes=PUBLIC_RENTAL_10Y',
    )

    expect(parseComplexSearchFilters(search)).toEqual({ rentalTypes: ['PUBLIC_RENTAL'] })
    expect(parseAnnouncementSearchFilters(search)).toEqual({ rentalTypes: ['PUBLIC_RENTAL'] })
  })

  it('최솟값이 최댓값보다 큰 범위는 양쪽 모두 복원하지 않는다', () => {
    const search = new URLSearchParams(
      [
        'complexMinDeposit=20000000',
        'complexMaxDeposit=10000000',
        'complexMinMonthlyRent=500000',
        'complexMaxMonthlyRent=100000',
        'complexMinExclusiveArea=84.5',
        'complexMaxExclusiveArea=36.5',
        'complexBuiltYearFrom=2026',
        'complexBuiltYearTo=2000',
      ].join('&'),
    )

    expect(parseComplexSearchFilters(search)).toEqual({})
  })

  it('각 namespace 초기화는 다른 namespace와 기존 query를 보존한다', () => {
    const withBoth = setAnnouncementSearchFilters(
      setComplexSearchFilters(
        new URLSearchParams('mapZoom=14.00&complexId=17'),
        COMPLEX_COMMON_FILTERS,
      ),
      ANNOUNCEMENT_FILTERS,
    )

    const withoutComplex = setComplexSearchFilters(withBoth, {})
    expect(parseComplexSearchFilters(withoutComplex)).toEqual({})
    expect(parseAnnouncementSearchFilters(withoutComplex)).toEqual(
      ANNOUNCEMENT_FILTERS,
    )
    expect(withoutComplex.get('mapZoom')).toBe('14.00')
    expect(withoutComplex.get('complexId')).toBe('17')

    const withoutAnnouncement = setAnnouncementSearchFilters(withBoth, {})
    expect(parseAnnouncementSearchFilters(withoutAnnouncement)).toEqual({})
    expect(parseComplexSearchFilters(withoutAnnouncement)).toEqual(
      COMPLEX_COMMON_FILTERS,
    )
    expect(withoutAnnouncement.get('mapZoom')).toBe('14.00')
    expect(withoutAnnouncement.get('complexId')).toBe('17')
  })
})
