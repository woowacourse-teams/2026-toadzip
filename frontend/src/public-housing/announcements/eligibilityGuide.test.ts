import { expect, it, vi } from 'vitest'
import type { AnnouncementSupplyTarget } from '../../housing/publicHousing'
import { applicantsFor, fetchEligibilityGuide, groupNames, shareConditions, summarizeApplicants, unlinkedNames, type EligibilityApplicant } from './eligibilityGuide'

const income = { name: '월소득', text: '가구원 수별 1인 344만원, 2인 470만원 이하', details: [] }
const assets = { name: '총자산', text: '2억 4,500만원 이하', details: [] }
const person = (names: string[], overrides: Partial<EligibilityApplicant> = {}): EligibilityApplicant =>
  ({ names, who: ['만 19세 이상', '세대원 모두 무주택'], limits: [], others: [], page: 8, unresolved: false, ...overrides })
const target = (label: string, applicationCondition: string | null = null) => ({ target: label, applicationCondition }) as AnnouncementSupplyTarget
const none = { targets: [], unlinked: [], others: [] }
const respond = (data: unknown) => vi.fn<typeof fetch>().mockResolvedValue(new Response(JSON.stringify({ data })))

it('이름과 신청 조건이 모두 같은 대상의 사람들만 찾고, 대상마다 다르면 하나로 뭉치지 않는다', async () => {
  const guide = (await fetchEligibilityGuide('7', new AbortController().signal, respond({
    availability: 'AVAILABLE', unlinked: [], others: [], targets: [
      { supplyTargets: [{ label: '청년', applicationCondition: '소득 있음' }, { label: '청년', applicationCondition: null }], applicants: [person(['청년'])] },
      { supplyTargets: [{ label: '고령자', applicationCondition: null }], applicants: [person(['고령자'])] },
    ],
  })))!

  expect(applicantsFor(guide, [target('청년', '소득 있음'), target('청년')])?.[0].names).toEqual(['청년'])
  expect(applicantsFor(guide, [target('청년', '소득 없음')])).toBeNull()
  expect(applicantsFor(guide, [target('청년'), target('고령자')])).toBeNull()
})

it('대상을 정하지 않은 안내를 고른 대상의 자격으로 보이지 않는다', () => {
  const everyone = { supplyTargets: [], applicants: [person(['청년']), person(['고령자'])] }
  const youth = { supplyTargets: [{ label: '청년', applicationCondition: null }], applicants: [person(['청년'])] }

  expect(applicantsFor({ ...none, targets: [everyone] }, [target('청년')])).toBeNull()
  expect(applicantsFor({ ...none, targets: [everyone] }, [target('전체')])).toHaveLength(2)
  expect(applicantsFor({ ...none, targets: [everyone, youth] }, [target('청년')])).toEqual(youth.applicants)
  expect(applicantsFor({ ...none, targets: [everyone, youth] }, [target('전체')])).toBeNull()
})

it('정리한 자격이 없으면 null이고, 모양이 다른 응답은 빈 안내로 넘기지 않는다', async () => {
  const { signal } = new AbortController()
  await expect(fetchEligibilityGuide('7', signal, respond({ availability: 'NOT_STRUCTURED', targets: [], unlinked: [], others: [] }))).resolves.toBeNull()
  await expect(fetchEligibilityGuide('7', signal, respond({ availability: 'AVAILABLE', targets: null, unlinked: [], others: [] }))).rejects.toThrow()
  await expect(fetchEligibilityGuide('7', signal, respond({
    availability: 'AVAILABLE', targets: [], unlinked: [{ ...person(['청년']), unresolved: undefined }], others: [],
  }))).rejects.toThrow()
})

it('정정공고의 안내를 받으면 그 쪽수로 지금 연 공고문을 펴지 않게 쪽수를 뺀다', async () => {
  const pageFrom = async (announcementId: number) => (await fetchEligibilityGuide('7', new AbortController().signal, respond({
    announcementId, availability: 'AVAILABLE', targets: [], unlinked: [person(['청년'])], others: [],
  })))!.unlinked[0].page
  await expect(pageFrom(7)).resolves.toBe(8)
  await expect(pageFrom(9)).resolves.toBeNull()
})

it('요약은 사람마다 다른 조건만 줄로 남기고, 상한은 모든 사람에게 있는지로 나눠 이름만 모은다', () => {
  expect(summarizeApplicants([
    person(['청년'], { who: ['만 19~39세', '미혼', '본인 무주택'], limits: [income, assets] }),
    person(['취업준비생'], { who: ['미혼', '취업준비생', '본인 무주택'], limits: [assets], others: ['청약통장에 가입해야 해요'] }),
  ], none, '청년')).toEqual({
    people: ['청년, 만 19~39세', '취업준비생'], anyCase: true,
    criteria: ['미혼', '본인 무주택', '총자산'], partialCriteria: ['월소득', '청약통장'], waived: [], note: '빠진 조건이 있을 수 있어요.',
  })
})

it('사람들이 한 갈래면 고른 대상을 되풀이하는 이름은 빼고, 다른 이름은 그 사람만 신청한다는 뜻이라 적는다', () => {
  const people = (names: string[], name: string | null) => summarizeApplicants([person(names)], none, name).people
  expect(people(['주거급여수급자'], '주거급여 수급자')).toEqual(['만 19세 이상, 세대원 모두 무주택'])
  expect(people(['일반공급 일반'], '일반')).toEqual(['만 19세 이상, 세대원 모두 무주택'])
  expect(people(['국가유공자 또는 그 유족', '참전유공자'], '국가 유공자 등')).toEqual(['국가유공자 또는 그 유족, 참전유공자'])
  expect(summarizeApplicants([person(['수급권자', '차상위계층'], { who: ['만 65세 이상'] })], none, null).people).toEqual(['수급권자, 차상위계층 가운데 만 65세 이상'])
  expect(people(['고령자', '장애인', '국가유공자', '보훈보상대상자'], null)).toEqual(['고령자, 장애인, 국가유공자 등'])
  // 일반공급이 함께 있으면 누구나 신청할 수 있으므로 고령자만 된다고 적지 않는다.
  expect(people(['일반공급', '고령자', '장애인', '국가유공자'], '전체')).toEqual(['만 19세 이상, 세대원 모두 무주택'])
  expect(people(['신혼부부', '주거약자형 신혼부부 · 고령자', '주거약자형 신혼부부 · 장애인'], null)).toEqual(['신혼부부, 주거약자형 신혼부부'])
})

it('누구인지 알려 주는 조건만 사람 줄에 두고, 순위로만 나뉘면 공통 조건을 신청할 수 있는 사람으로 적는다', () => {
  expect(summarizeApplicants([person(['신혼부부'], { who: ['혼인 7년 이내', '세대원 모두 무주택'], limits: [income] })], none, '신혼부부'))
    .toMatchObject({ people: ['혼인 7년 이내'], criteria: ['세대원 모두 무주택', '월소득'] })
  expect(summarizeApplicants([person(['1순위'], { others: ['주택청약종합저축에 6회 이상 납입'] }), person(['2순위'], { others: ['주택청약종합저축에 가입'] })], none, null))
    .toMatchObject({ people: ['만 19세 이상, 세대원 모두 무주택'], criteria: ['청약통장'], note: '빠진 조건이 있을 수 있어요.' })
})

it('문장으로 온 소득·거주·청약통장 조건은 이름을 적고, 이름을 댈 수 없으면 더 있다고 알린다', () => {
  const summary = (others: string[], guide = none) => summarizeApplicants([person(['일반'], { limits: [assets], others })], guide, '일반')
  expect(summary(['소득기준은 신청주택 면적 별로 다릅니다.', '거주: 당해 주택건설지역에 거주하는 무주택세대구성원'])).toMatchObject({
    criteria: ['소득', '총자산', '거주지역'], note: '빠진 조건이 있을 수 있어요.',
  })
  // 일한 기간은 소득 기준이 아니다.
  expect(summary(['소득이 있는 업무에 종사한 기간이 총 5년 이내인 자'])).toMatchObject({ criteria: ['총자산'], note: '이 밖에 확인할 조건이 더 있어요.' })
})

it('무주택 같은 공통 조건만 알면 누가 대상인지 공고문에서 확인하라고 한다', () => {
  expect(summarizeApplicants([person(['한부모가족'], { who: ['한부모가족', '세대원 모두 무주택'] })], none, '한부모가족'))
    .toMatchObject({ people: ['세대원 모두 무주택'], note: '자세한 대상은 공고문에서 확인해 주세요.' })
})

it('어느 모집인지 모르는 사람들은 이름이 이어지는 대상에만 알리고, 없으면 어디서나 알린다', () => {
  const guide = { ...none, unlinked: [person(['예비신혼부부']), person(['장기종사자'])],
    targets: ['신혼부부', '청년(소득 없음)'].map((label) => ({ supplyTargets: [{ label, applicationCondition: null }], applicants: [] })) }
  expect(unlinkedNames(guide, '신혼부부')).toEqual(['예비신혼부부', '장기종사자'])
  expect(unlinkedNames(guide, '청년(소득 없음)')).toEqual(['장기종사자'])
})

it('예비부부에게만 설명이 붙은 무주택도 모두에게 걸린 조건으로 한 번만 적는다', () => {
  const explained = '세대원 모두 무주택(예비부부는 결혼해서 꾸릴 세대)'
  const couple = person(['예비신혼부부'], { who: ['부부 또는 예비부부', explained] })
  expect(shareConditions([couple, person(['한부모가족'], { who: ['한부모가족', '세대원 모두 무주택'] })])).toMatchObject({
    who: [explained], cases: [{ who: ['부부 또는 예비부부'] }, { who: ['한부모가족'] }],
  })
  const account = '본인이나 배우자가 청약통장에 가입해야 해요'
  expect(shareConditions([person(['신혼부부'], { others: [account] }), person(['한부모가족'], { others: [`${account} (단, 한부모가족은 본인만 해당)`] })]).others)
    .toEqual([`${account} (단, 한부모가족은 본인만 해당)`])
  // 무주택을 보지 않는 사람이 섞이면 모두에게 걸린 조건으로 올리지 않는다.
  expect(shareConditions([couple, person(['청년'], { who: ['본인 무주택'] })]).who).toEqual([])
})

it('앞말이 같은 이름은 빠뜨리지 않고 앞말과 자세한 이름으로 나눈다', () => {
  expect(groupNames(['일반공급 신혼부부', '주거약자용 신혼부부 · 고령자', '주거약자용 신혼부부 · 장애인'])).toEqual({
    heads: ['일반공급 신혼부부', '주거약자용 신혼부부'], details: ['주거약자용 신혼부부: 고령자, 장애인'],
  })
})
