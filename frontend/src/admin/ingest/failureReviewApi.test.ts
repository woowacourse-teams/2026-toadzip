import { beforeEach, expect, it, vi } from 'vitest'
import { requestManagementApi } from '../management/api'
import { getFailureReviews, retryLhRefinement } from './failureReviewApi'

vi.mock('../management/api',()=>({requestManagementApi:vi.fn()}))
const response={items:[{
  id:1,category:'refinement',sourceKey:'SH:notice',source:'SH_ANNOUNCEMENT',reason:'SOURCE_REFINEMENT_FAILED',
  detail:'원천 정제를 완료하지 못했습니다.',status:'PENDING',lastOccurredAt:'2026-10-03T00:00:00Z',occurrenceCount:2,
  recurrenceCount:1,lastResolvedAt:'2026-10-02T00:00:00Z',lastExecutionId:'run-1',
  sourceAnnouncementIdentifier:'SH:notice',targetName:'공고',
  metadata:{},productLinkStatus:'UNKNOWN',product:null,
}],page:0,totalElements:1,totalPages:1,hasNext:false}
beforeEach(()=>{ vi.mocked(requestManagementApi).mockReset() })

it('서버의 전체 건수와 대상 불확실성을 보존하고 조회·취소 조건을 전달한다',async()=>{
  vi.mocked(requestManagementApi).mockResolvedValue(response)
  const signal=new AbortController().signal
  const result=await getFailureReviews('announcement','refinement','PENDING',0,signal)
  expect(requestManagementApi).toHaveBeenCalledWith('/api/admin/ingest/failure-reviews?domain=announcement&category=refinement&status=PENDING&page=0&size=20','GET',undefined,signal)
  expect(result).toMatchObject({totalElements:1,totalPages:1,items:[{target:'공고',productLinkStatus:'UNKNOWN',product:null,recurrenceCount:1}]})
  expect(result.items[0]).toMatchObject({name:'공고',identifier:'SH:notice'})
})

it('LH 정제 오류 ID와 처리 방법을 POST로 전달하고 다른 오류의 결과를 거절한다', async () => {
  const item = {...response.items[0], source:'LH_ANNOUNCEMENT'}
  vi.mocked(requestManagementApi).mockResolvedValue(item)
  expect(await retryLhRefinement(1, 'RECOLLECT')).toMatchObject({id:1,status:'PENDING'})
  expect(requestManagementApi).toHaveBeenCalledWith('/api/admin/ingest/failure-reviews/refinement/1/retry?mode=RECOLLECT','POST')
  await expect(retryLhRefinement(2,'REFINE')).rejects.toThrow('오류 검토 응답 형식')
})

it.each([
  {totalElements:-1}, {items:[{...response.items[0],category:'toString'}]},
  {items:[{...response.items[0],category:'announcement'}]},
  {items:[{...response.items[0],status:'SUCCESS'}]},
  {items:[{...response.items[0],productLinkStatus:'EXISTS'}]},
  {items:[{...response.items[0],productLinkStatus:'EXISTS',product:{id:'../../admin'}}]},
])('손상된 건수·종류·상태·제품 링크를 거절한다: %j',async change=>{
  vi.mocked(requestManagementApi).mockResolvedValue({...response,...change})
  await expect(getFailureReviews('announcement','all','ALL',0)).rejects.toThrow('오류 검토 응답 형식')
})

it('대상 이름이 없으면 이름을 지어내지 않고 원천 식별자를 따로 넘긴다',async()=>{
  vi.mocked(requestManagementApi).mockResolvedValue({...response,items:[{...response.items[0],targetName:null,
    sourceAnnouncementIdentifier:null,sourceKey:'03:06:07:2015122300021066',metadata:{}}]})
  expect((await getFailureReviews('announcement','all','PENDING',0)).items[0]).toMatchObject({
    name:null,identifier:'03:06:07:2015122300021066',target:'03:06:07:2015122300021066'})
})

it('조회 실패를 빈 데이터로 바꾸지 않는다',async()=>{
  vi.mocked(requestManagementApi).mockRejectedValue(new Error('권한 없음'))
  await expect(getFailureReviews('complex','all','PENDING',0)).rejects.toThrow('권한 없음')
})

it('검색어와 선택한 실행을 서버 조회에 전달한다',async()=>{
  vi.mocked(requestManagementApi).mockResolvedValue(response)
  await getFailureReviews('complex','all','PENDING',0,undefined,{
    keyword:'한스빌',executionId:'0208a423-2bcb-4934-a2e4-feb82291aa67',
  })
  const url=new URL(String(vi.mocked(requestManagementApi).mock.lastCall?.[0]),'https://local.test')
  expect(url.searchParams.get('keyword')).toBe('한스빌')
  expect(url.searchParams.get('executionId')).toBe('0208a423-2bcb-4934-a2e4-feb82291aa67')
})
