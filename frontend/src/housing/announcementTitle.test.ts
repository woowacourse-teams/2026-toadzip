import { describe, expect, it } from 'vitest'
import { isCorrectedAnnouncement, readableAnnouncementTitle } from './announcementTitle'

describe('readableAnnouncementTitle', () => {
  it.each([
    ['[정정공고]20261207_부천시 행복주택 예비입주자 모집공고', '부천시 행복주택 예비입주자 모집공고'],
    ['[정정공고][정정공고] 아산 · 천안지역 국민임대주택 자격완화 예비입주자 모집(2026.11.16.)', '아산 · 천안지역 국민임대주택 자격완화 예비입주자 모집'],
    ["[정정공고]('26.10.21. 정정) 창녕영산 1BL 행복주택 예비입주자 모집 공고 ('26.10.07. 공고)", '창녕영산 1BL 행복주택 예비입주자 모집 공고'],
    ["('26.11.16.) 고창무장, 고창황산 국민임대 예비자 모집 공고", '고창무장, 고창황산 국민임대 예비자 모집 공고'],
    ['2026.10.15. 창원시 행복주택 예비입주자 모집공고(창원노산,창원석동)', '창원시 행복주택 예비입주자 모집공고(창원노산,창원석동)'],
    ['고흥도양 통합공공임대(고령자복지주택) 최초 입주자모집(2026.12.03.공고)', '고흥도양 통합공공임대(고령자복지주택) 최초 입주자모집'],
    ['남해창선 고령자복지주택(영구) 입주자 모집 공고(2026.12.02.공고일)', '남해창선 고령자복지주택(영구) 입주자 모집 공고'],
    ['나주용산1 영구임대주택 예비입주자 모집 (입주자모집공고일 : 2026.11.30.)', '나주용산1 영구임대주택 예비입주자 모집'],
    ['서귀포동홍3 영구임대주택 예비입주자 모집 공고(공고일 `26.11.16)', '서귀포동홍3 영구임대주택 예비입주자 모집 공고'],
    ['괴산증평3 영구임대주택 예비입주자 모집 공고[2026.12.14]', '괴산증평3 영구임대주택 예비입주자 모집 공고'],
    ['제9차 장기전세주택2(미리내집) 입주자 모집 공고(2026. 12. 21.)', '제9차 장기전세주택2(미리내집) 입주자 모집 공고'],
  ])('기관이 붙인 정정·날짜 표기를 뗀다: %s', (title, expected) => {
    expect(readableAnnouncementTitle(title)).toBe(expected)
  })

  it.each([
    '2026년 서울특별시 영구임대주택 예비입주자 모집',
    '파주운정A4BL(별하람3) 10년 공공임대주택리츠 예비입주자 모집(무순위)',
    '[선계약후검증]이천갈산3 국민임대주택 추가 모집',
    '정읍상동2.3 국민임대주택 예비입주자 모집 공고',
    '칠곡왜관4 국민임대아파트 예비입주자 모집 (39형, 46형)',
  ])('모집 조건과 이름 속 숫자는 남긴다: %s', (title) => {
    expect(readableAnnouncementTitle(title)).toBe(title)
  })

  it('떼고 남는 이름이 없으면 원래 이름을 그대로 보인다', () => {
    expect(readableAnnouncementTitle('[정정공고]')).toBe('[정정공고]')
  })
})

it('유형이 정정이거나 이름이 [정정공고]로 시작하면 정정공고다', () => {
  expect(isCorrectedAnnouncement({ publicationType: 'CORRECTION', title: '모집공고' })).toBe(true)
  expect(isCorrectedAnnouncement({ publicationType: 'ORIGINAL', title: '[정정공고]충주시지역 모집' })).toBe(true)
  expect(isCorrectedAnnouncement({ publicationType: 'ORIGINAL', title: '충주시지역 모집' })).toBe(false)
  expect(isCorrectedAnnouncement({ title: null })).toBe(false)
})
