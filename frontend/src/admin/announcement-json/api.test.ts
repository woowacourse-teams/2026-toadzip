import { expect, it, vi } from 'vitest'
import { applyJsonUpdate, previewJsonUpdate } from './api'
import { requestManagementApi } from '../management/api'
import { assembledSheet, assembleReview } from '../announcement-pdf/review'
import { savedSheet, scenario } from '../announcement-pdf/fixtures/workspace'
vi.mock('../management/api', () => ({ requestManagementApi: vi.fn() }))
// 상세 응답 검증은 managementContract 테스트가 맡는다. 화면 픽스처의 상세는 서버 응답 모양이 아니라 그대로 통과시킨다.
vi.mock('../management/managementContract', async original => ({ ...await original<typeof import('../management/managementContract')>(), parseManagementDetail: (value: unknown) => value }))

it('미리보기 요청은 공급표 하나만 보내고 옛 공급행 저장 방식(rows·saveMode·lhSourceRowIdentifier·newGroups)을 보내지 않는다', async () => {
  // 한스빌은 공고문이 두 주택형의 모집수를 함께 적은 공고라, 예전에는 새 공통 모집 묶음(newGroups)을 보냈다.
  const { review, workspace } = scenario('hansville', undefined, extracted => savedSheet(extracted, { id: 3055, name: '익산한스빌' }))
  const input = assembleReview(review, workspace, { reason: 'PDF 대조', sourceUrl: 'https://example.com/notice', sourcePage: '4' })
  vi.mocked(requestManagementApi).mockResolvedValue({ confirmationToken: 'all', fields: [], schedules: [], attachments: [], warnings: [],
    supply: { confirmationToken: 'supply', before: workspace.supply.sheet, after: assembledSheet(review, workspace), warnings: [] } })
  await expect(previewJsonUpdate('29', input)).resolves.toMatchObject({ supply: { confirmationToken: 'supply' } })
  const body = JSON.stringify(vi.mocked(requestManagementApi).mock.calls[0][2])
  for (const field of ['rows', 'supplyRows', 'saveMode', 'lhSourceRowIdentifier', 'newGroups']) expect(body).not.toContain(`"${field}"`)
  expect(body).toContain('"sheet"')
})

it('적용 요청은 신청자격을 반영할 PDF 해시를 함께 보내고, 응답의 신청자격 결과를 읽으며 모양이 틀리면 거절한다', async () => {
  const { review, workspace } = scenario('hansville', undefined, extracted => savedSheet(extracted, { id: 3055, name: '익산한스빌' }))
  const input = assembleReview(review, workspace, { reason: 'PDF 대조', sourceUrl: 'https://example.com/notice', sourcePage: '4' })
  const eligibility = { published: false, notices: [], error: '신청자격 추출 결과가 없습니다.' }
  vi.mocked(requestManagementApi).mockResolvedValueOnce({ ...workspace, eligibility })
  await expect(applyJsonUpdate('29', input, 'token', { eligibilityPdfSha256: 'a'.repeat(64) })).resolves.toMatchObject({ snapshotToken: workspace.snapshotToken, eligibility })
  expect(vi.mocked(requestManagementApi).mock.lastCall?.[2]).toEqual({ request: input, confirmationToken: 'token', eligibilityPdfSha256: 'a'.repeat(64) })

  // 신청자격을 반영하지 않은 적용은 eligibility가 null이다.
  vi.mocked(requestManagementApi).mockResolvedValueOnce({ ...workspace, eligibility: null })
  await expect(applyJsonUpdate('29', input, 'token')).resolves.toMatchObject({ eligibility: null })
  vi.mocked(requestManagementApi).mockResolvedValueOnce({ ...workspace, eligibility: { published: 'yes', notices: [], error: null } })
  await expect(applyJsonUpdate('29', input, 'token')).rejects.toThrow('공고 보정 응답이 올바르지 않습니다.')
})
