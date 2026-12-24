import { describe, expect, it } from 'vitest'
import fixtures from './fixtures/scenarios.json'
import { readExtraction } from './extraction'
import { canonicalTarget, checkAnnouncement, missingHousingType, proposeSchedules } from './matching'

function scenario(name: keyof typeof fixtures) {
  const fixture = fixtures[name]
  const result = readExtraction(JSON.stringify(fixture.extraction))
  if (!result.ok) throw new Error(result.error)
  const events = fixture.events.map(event => ({ id: event.id, data: event, complexName: event.complexName }))
  return { extraction: result.value, events }
}

describe('공고 보정 대응 제안', () => {
  it('수집 공고명의 공고일·공고 표기를 무시하고 PDF 공고명·공고일이 현재 공고와 같은지 확인한다', () => {
    const { extraction } = scenario('hansville')
    expect(checkAnnouncement(extraction, { name: '익산한스빌 국민임대주택 예비입주자 자격완화 모집 공고(2026.10.08)', postedDate: '2026-10-08' }).map(check => check.matches)).toEqual([true, true])
    expect(checkAnnouncement(extraction, { name: '광주첨단 H-1,2,3BL 행복주택 예비입주자 모집공고', postedDate: '2026-10-15' }).map(check => check.matches)).toEqual([false, false])
    expect(checkAnnouncement({ ...extraction, announcement: {} }, { name: '익산한스빌', postedDate: null }).map(check => check.matches)).toEqual([null, null])
    // 정정공고 PDF에 적힌 원공고 공고일(앞선 날짜)은 다른 공고의 PDF라고 판단하지 않는다.
    expect(checkAnnouncement(extraction, { name: '[정정공고]익산한스빌 국민임대주택 예비입주자 자격완화 모집 공고', postedDate: '2026-10-10' })[1].matches).toBeNull()
    expect(checkAnnouncement(extraction, { name: '익산한스빌 국민임대주택 예비입주자 자격완화 모집 공고', postedDate: '2026-10-10' })[1].matches).toBe(false)
  })

  it('괄호 위치와 어순이 달라도 같은 단어로 된 공고명은 같은 공고로 본다', () => {
    const { extraction } = scenario('hansville')
    const jeonju = { ...extraction, announcement: { ...extraction.announcement, name: '전주시 영구임대주택 (전주평화1, 전주평화4) 예비입주자 모집' } }
    const current = { name: '전주시(전주평화1,전주평화4) 영구임대주택 예비입주자 모집 공고(공고일:2026.02.10.)' }
    expect(checkAnnouncement(jeonju, current)[0].matches).toBe(true)
    expect(checkAnnouncement(jeonju, { name: '전주시(전주평화1,전주평화5) 영구임대주택 예비입주자 모집 공고' })[0].matches).toBe(false)
    const gimje = { ...extraction, announcement: { ...extraction.announcement, name: '김제검산1 영구임대주택 예비입주자 모집' } }
    expect(checkAnnouncement(gimje, { name: '김제검산1단지 영구임대주택 예비입주자 모집 공고(상시모집)' })[0].matches).toBe(true)
    expect(checkAnnouncement(gimje, { name: '김제검산10단지 영구임대주택 예비입주자 모집 공고' })[0].matches).toBe(false)
  })

  it('소득 유무·가운뎃점·괄호 표기만 다른 공급대상 이름은 같은 이름으로 맞춘다', () => {
    expect(['청년(소득無)', '청년소득(○)', '청년(소득 X)', '고령자(주거약자용)', '신혼부부· 한부모가족', '신혼부부․ 한부모가족', '신혼부부ㆍ한부모가족', '「가」군'].map(canonicalTarget))
      .toEqual(['청년(소득 없음)', '청년(소득 있음)', '청년(소득 없음)', '고령자(주거약자용)', '신혼부부·한부모가족', '신혼부부·한부모가족', '신혼부부·한부모가족', '가군'])
  })

  it('광주첨단의 단지별 일정을 이름이 아닌 유형과 기간으로 대응한다', () => {
    const { extraction, events } = scenario('gwangju')
    const proposed = proposeSchedules(extraction, events)
    expect(proposed[0].existingIds).toHaveLength(3)
    expect(proposed[1].existingIds).toEqual([])
    expect(proposed[2].existingIds).toHaveLength(3)
    expect(proposed[3]).toMatchObject({ existingIds: expect.any(Array), needsConfirmation: true })
    expect(proposed[3].existingIds).toHaveLength(3)
    expect(new Set(proposed.flatMap(item => item.existingIds)).size).toBe(12)
  })

  it('표 머리글뿐인 일정 근거는 확인이 필요하다', () => {
    const { extraction, events } = scenario('hansville')
    expect(proposeSchedules(extraction, events)[1]).toMatchObject({ existingIds: [], needsConfirmation: true })
  })

})

it('단지를 정했는데 같은 전용면적 주택형이 없을 때만 새 주택타입 후보를 돌려준다', () => {
  const types = [{ id: 1, name: '26', exclusiveArea: 26.37, supplyArea: null, householdCount: null }]
  expect(missingHousingType(7, types, ' 39.8500 ', 39.85, 55.2)).toEqual({ name: '39.8500', exclusiveArea: 39.85, supplyArea: 55.2 })
  expect(missingHousingType(7, types, '26', 26.37, null)).toBeNull()
  expect(missingHousingType(null, types, '39', 39.85, null)).toBeNull()
  expect(missingHousingType(7, types, '39', null, null)).toBeNull()
  // 서버 주택형 면적 형식: 전용면적은 0보다 크고 소수 넷째 자리까지, 공급면적은 형식이 맞지 않으면 비운다.
  expect(missingHousingType(7, types, '39', 0, null)).toBeNull()
  expect(missingHousingType(7, types, '39', 39.85125, null)).toBeNull()
  expect(missingHousingType(7, types, '39', 39.85, 55.21255)).toEqual({ name: '39', exclusiveArea: 39.85, supplyArea: null })
})


it('서로 다른 단지의 접수 기간을 덮는 추출 일정은 어느 단지에도 미리 연결하지 않는다', () => {
  const { extraction, events } = scenario('gwangju')
  const schedule = { ...extraction.schedules[0], startAt: '2026-05-10T09:00:00', endAt: '2026-05-15T18:00:00' }
  const split = [10, 15].map((date, index) => ({ ...events[0], id: index + 1, complexName: '단지' + index,
    data: { ...schedule, startAt: '2026-05-' + date + 'T09:00:00', endAt: '2026-05-' + date + 'T18:00:00' } }))
  expect(proposeSchedules({ ...extraction, schedules: [schedule] }, split)[0]).toMatchObject({ existingIds: [], needsConfirmation: true })
})

it('접수일이 같아도 시간이 다른 두 단지를 묶지 않고 종료일과 근거가 어긋나면 확인을 요청한다', () => {
  const { extraction } = scenario('hansville')
  const schedule = { ...extraction.schedules[0], startAt: '2026-10-21T09:00:00', endAt: '2026-10-21T18:00:00' }
  const input = { ...extraction, schedules: [schedule], evidence: [{ path: 'schedules[0]', page: 1, quote: '접수 2026.10.21.' }] }
  const events = [9, 14].map(hour => ({ id: hour, complexName: String(hour), data: { ...schedule, startAt: '2026-10-21T' + String(hour).padStart(2, '0') + ':00:00' } }))
  expect(proposeSchedules(input, events)[0]).toMatchObject({ existingIds: [], needsConfirmation: true })
  expect(proposeSchedules(input, events.slice(0, 1))[0].needsConfirmation).toBe(false)
  input.evidence[0].quote = '접수 2026.10.21. ~ 10.23.'
  expect(proposeSchedules(input, [])[0].needsConfirmation).toBe(true)
  schedule.endAt = '2026-10-23T18:00:00'
  expect(proposeSchedules(input, [])[0].needsConfirmation).toBe(false)
  schedule.endAt = '2026-10-24T18:00:00'
  expect(proposeSchedules(input, [])[0].needsConfirmation).toBe(true)
})

it('전에 저장한 공고 전체 일정은 같은 날짜로 기관이 준 단지별 일정이 있어도 그 일정과 짝짓는다', () => {
  const { extraction } = scenario('hansville')
  const plan = (name: string, startAt: string, endAt: string) => ({ ...extraction.schedules[0], scheduleType: 'APPLICATION', name, startAt, endAt })
  const onSite = plan('현장·인터넷 접수', '2026-12-01T10:00:00', '2026-12-02T16:00:00')
  const online = plan('인터넷 접수', '2026-11-30T10:00:00', '2026-12-01T16:00:00')
  const input = { ...extraction, schedules: [online, onSite], evidence: [
    { path: 'schedules[0]', page: 1, quote: "'26.11.30. ~ '26.12.01." }, { path: 'schedules[1]', page: 1, quote: "'26.12.01. ~ '26.12.02." }] }
  const agency = ['13단지', '14단지'].map((complexName, index) => ({ id: index + 1, complexName, data: { ...onSite, name: '접수', endAt: '2026-12-02T16:10:00' } }))
  const saved = { id: 9, complexName: null, data: { ...onSite, startAt: '2026-12-01T10:00' } }

  expect(proposeSchedules(input, [...agency, saved])).toMatchObject([
    // 기관의 단지별 일정은 현장·인터넷 접수와 날짜가 같다. 기간이 겹친다고 인터넷 접수로 고치자고 하지 않는다.
    { existingIds: [], needsConfirmation: false }, { existingIds: [9], needsConfirmation: false }])

  // 시각까지 같은 두 일정은 이름으로 나누어 짝짓고, 저장한 일정 하나를 두 번 쓰지 않는다.
  const twin = { ...input, schedules: [{ ...onSite, name: '방문 접수' }, onSite], evidence: input.evidence.map(item => ({ ...item, quote: "'26.12.01. ~ '26.12.02." })) }
  expect(proposeSchedules(twin, [saved]).map(item => item.existingIds)).toEqual([[], [9]])
})
