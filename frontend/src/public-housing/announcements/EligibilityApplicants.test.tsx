import { fireEvent, render, screen, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import type { AnnouncementSupplyTarget } from '../../housing/publicHousing'
import { EligibilityApplicants } from './EligibilityApplicants'
import { applicantsFor, fetchEligibilityGuide, type EligibilityApplicant } from './eligibilityGuide'

const income = { name: '월소득', text: '가구원 수별 1인 344만원, 2인 470만원 이하', details: ['함께 사는 세대원을 모두 합친 금액'] }
const assets = { name: '총자산', text: '2억 4,500만원 이하', details: [] }
const person = (names: string[], overrides: Partial<EligibilityApplicant> = {}): EligibilityApplicant =>
  ({ names, who: ['만 19세 이상', '세대원 모두 무주택'], limits: [], others: [], page: 8, unresolved: false, ...overrides })
const target = (label: string, applicationCondition: string | null = null) => ({ target: label, applicationCondition }) as AnnouncementSupplyTarget
const none = { unlinked: [], others: [] }
const respond = (data: unknown) => vi.fn<typeof fetch>().mockResolvedValue(new Response(JSON.stringify({ data })))

it('누가 신청하는지 먼저 보이고 금액과 확인할 항목은 펼치면 보인다', () => {
  const openDocument = vi.fn()
  render(<EligibilityApplicants target="청년" guide={none} onOpenDocument={openDocument}
    applicants={[person(['청년'], { who: ['만 19~39세', '미혼'], limits: [income, assets], others: ['청약통장에 가입한 사람'] })]} />)

  const group = screen.getByRole('group', { name: '청년 신청 자격' })
  expect(group).toHaveTextContent('만 19~39세 · 미혼')
  expect(group).toHaveTextContent('월소득, 총자산 기준도 있어요.')
  expect(group).not.toHaveTextContent('344만원')
  // 제목에 적힌 '청년'은 되풀이하지 않는다.
  expect(screen.queryByText('청년')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: '청년 신청 자격 자세히 보기' }))

  expect(group).toHaveTextContent('가구원 수별 1인 344만원, 2인 470만원 이하')
  expect(group).toHaveTextContent('청약통장에 가입한 사람')
  fireEvent.click(screen.getByRole('button', { name: '공고문 8쪽에서 확인하기' }))
  expect(openDocument).toHaveBeenCalledOnce()
})

it('여러 사람들에게 똑같이 걸린 조건은 한 번만 적고 서로 다른 조건은 그 사람 옆에 둔다', () => {
  render(<EligibilityApplicants target="가군" guide={none} applicants={[
    person(['국가유공자', '참전유공자'], { limits: [income, assets], others: ['임대료는 소득에 따라 달라요', '유공자 확인원'] }),
    person(['65세 이상 수급권자'], { who: ['만 65세 이상', '세대원 모두 무주택'], limits: [assets], others: ['임대료는 소득에 따라 달라요'] }),
  ]} />)
  fireEvent.click(screen.getByRole('button', { name: '가군 신청 자격 자세히 보기' }))

  const [veterans, elderly] = screen.getAllByRole('listitem')
  expect(veterans).toHaveTextContent('국가유공자, 참전유공자')
  expect(within(veterans).getByText('월소득')).toBeInTheDocument()
  expect(elderly).toHaveTextContent('만 65세 이상')
  expect(elderly).not.toHaveTextContent('월소득')
  expect(screen.getAllByText('세대원 모두 무주택')).toHaveLength(1)
  expect(screen.getAllByText('2억 4,500만원 이하')).toHaveLength(1)
  expect(screen.getAllByText('임대료는 소득에 따라 달라요')).toHaveLength(1)
  expect(within(veterans).getByText('유공자 확인원')).toBeInTheDocument()
})

it('신청할 수 있는 사람이 정해져 있으면 한 가지 경우여도 이름을 적는다', () => {
  render(<EligibilityApplicants target="국가 유공자 등" guide={none} applicants={[person(['국가유공자 또는 그 유족', '참전유공자'])]} />)

  // 이름이 없으면 만 19세 이상 무주택자 누구나 신청할 수 있는 것으로 읽힌다.
  expect(screen.getByText('국가유공자 또는 그 유족, 참전유공자')).toBeInTheDocument()
})

it('접힌 자리에 보이지 않는 조건이 남아 있으면 더 있다고 알린다', () => {
  render(<EligibilityApplicants target="일반공급" guide={none}
    applicants={[person(['일반공급'], { limits: [assets], others: ['공고문 표3의 “월평균소득 기준”을 충족하여야 합니다.'] })]} />)

  expect(screen.getByText('총자산 기준도 있어요. 이 밖에 확인할 조건이 더 있어요.')).toBeInTheDocument()
})

it('금액으로 풀지 못한 기준 중위소득 비율은 무엇인지 설명한다', () => {
  render(<EligibilityApplicants target="청년" guide={none} applicants={[person(['청년'], { others: ['소득: 기준 중위소득의 100% 이하'] })]} />)
  fireEvent.click(screen.getByRole('button', { name: '청년 신청 자격 자세히 보기' }))

  expect(screen.getByText('기준 중위소득은 정부가 해마다 정하는 금액이에요. 가구원 수마다 달라요.')).toBeInTheDocument()
})

it('누가 해당하는지 정리하지 못한 대상은 접힌 자리에서도 그렇다고 적는다', () => {
  render(<EligibilityApplicants target="일자리 연계형" guide={none} applicants={[person(['일자리 연계형'], { unresolved: true })]} />)

  // 이 말이 없으면 만 19세 이상 무주택자 누구나 신청할 수 있는 것으로 읽힌다.
  expect(screen.getByText('누가 해당하는지는 아직 정리하지 못했어요. 공고문에서 확인해 주세요.')).toBeInTheDocument()
})

it('공고 전체에 걸린 내용과 모집을 확인하지 못한 자격을 펼친 자리에 적는다', () => {
  render(<EligibilityApplicants target="청년" applicants={[person(['청년'])]}
    guide={{ others: ['외국인은 신청할 수 없습니다.'], unlinked: [person(['장기종사자'], { who: [], others: ['미성년 자녀가 있는 사람'] })] }} />)
  expect(screen.queryByText('외국인은 신청할 수 없습니다.')).not.toBeInTheDocument()

  fireEvent.click(screen.getByRole('button', { name: '청년 신청 자격 자세히 보기' }))

  expect(screen.getByText('외국인은 신청할 수 없습니다.')).toBeInTheDocument()
  expect(screen.getByText('장기종사자')).toBeInTheDocument()
  expect(screen.getByText('어느 모집에 해당하는지는 공고문에서 확인해 주세요.')).toBeInTheDocument()
})

it('경우가 많으면 몇 가지만 먼저 보인다', () => {
  render(<EligibilityApplicants target="나군" guide={none} applicants={['가', '나', '다', '라', '마'].map((name) => person([name], { who: [name] }))} />)

  expect(screen.getAllByRole('listitem')).toHaveLength(3)
  expect(screen.getByText('이 밖에 2가지 경우가 더 있어요.')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: '나군 신청 자격 자세히 보기' }))
  expect(screen.getAllByRole('listitem')).toHaveLength(5)
})

it('이름과 신청 조건이 모두 같은 대상의 사람들만 찾고, 대상마다 다르면 하나로 뭉치지 않는다', async () => {
  const guide = (await fetchEligibilityGuide('7', new AbortController().signal, respond({
    availability: 'AVAILABLE', unlinked: [], others: [], targets: [
      { supplyTargets: [{ label: '청년', applicationCondition: '소득 있음' }, { label: '청년', applicationCondition: null }], applicants: [person(['청년'])] },
      { supplyTargets: [{ label: '대학생', applicationCondition: null }], applicants: [person(['대학생'], { unresolved: true })] },
    ],
  })))!

  expect(applicantsFor(guide, [target('청년', '소득 있음'), target('청년')])?.[0].names).toEqual(['청년'])
  expect(applicantsFor(guide, [target('대학생')])?.[0].unresolved).toBe(true)
  expect(applicantsFor(guide, [target('청년', '소득 없음')])).toBeNull()
  expect(applicantsFor(guide, [target('청년'), target('대학생')])).toBeNull()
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
