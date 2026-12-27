import { describe, expect, it } from 'vitest'
import type { CheckView, ConditionProfile, FactValue, ListConditionResult, ProfileField, TypeView } from '../../user/conditions/conditionsModel'
import { GUIDANCE_KIND_LABEL, comparisonAnswer, editableFields, evidenceGroups, evidenceLabel, groupTypes, listResultText, sortChecks, typeSummary, withTypeSuffix } from './comparisonPresentation'

const check = (status: CheckView['status'], extra: Partial<CheckView> = {}): CheckView => ({
  id: status, label: '세대 소득', status, mine: null, criterion: '', basis: null, evidence: null, fields: ['HOUSEHOLD_MONTHLY_INCOME'], missingReason: null, ...extra,
})
const type = (status: TypeView['status'], extra: Partial<TypeView> = {}): TypeView => ({
  key: status, label: '청년', status, units: '', checks: [], guidances: [], ...extra,
})

const answerOf = (...types: TypeView[]) => comparisonAnswer(groupTypes(types))
const summaryOf = (view: TypeView) => { const { status, reason } = typeSummary(groupTypes([view])[0]); return `${status} · ${reason}` }

describe('이 공고에 지원할 수 있는지 답하기', () => {
  it('맞는 유형이 하나라도 있으면 그 유형 이름으로 답한다', () => {
    expect(answerOf(type('INELIGIBLE', { label: '고령자' }), type('ELIGIBLE'))).toMatchObject({ state: 'MATCHED', title: '청년 유형에 지원할 수 있어요', fields: [] })
    const many = ['청년', '대학생', '고령자'].map((label) => type('ELIGIBLE', { key: label, label }))
    expect(answerOf(...many.slice(0, 2)).title).toBe('청년, 대학생 유형에 지원할 수 있어요')
    expect(answerOf(...many).title).toBe('청년 등 3개 유형에 지원할 수 있어요')
    // 유형이 하나뿐이면 이름을 다시 부르지 않는다.
    expect(answerOf(type('ELIGIBLE')).title).toBe('이 공고에 지원할 수 있어요')
  })

  it('입력이 남은 유형만 있으면 무엇을 넣어야 아는지 답하고 필요한 항목을 중복 없이 모은다', () => {
    const income = check('INPUT_NEEDED'); const house = check('INPUT_NEEDED', { fields: ['FAMILY_OWNS_HOUSE'] })
    expect(answerOf(type('UNDETERMINED', { checks: [income] }), type('INELIGIBLE', { key: 'x', label: '고령자' })))
      .toMatchObject({ state: 'NEED', title: '세대 합산 월소득만 입력하면 알 수 있어요', fields: ['HOUSEHOLD_MONTHLY_INCOME'] })
    expect(answerOf(type('UNDETERMINED', { checks: [income] }), type('UNDETERMINED', { key: 'x', label: '고령자', checks: [house, income] })))
      .toMatchObject({ title: '2가지만 입력하면 알 수 있어요', message: '청년, 고령자 유형에 지원할 수 있는지 바로 알려 드릴게요.', fields: ['HOUSEHOLD_MONTHLY_INCOME', 'FAMILY_OWNS_HOUSE'] })
  })

  it('입력만으로 답이 나오지 않는 자격이 있으면 알 수 있다고 약속하지 않는다', () => {
    const recipient = type('UNDETERMINED', { key: 'r', label: '수급자', checks: [check('INPUT_NEEDED', { fields: ['FAMILY_OWNS_HOUSE'] })],
      qualifications: [{ title: '주거급여수급자', body: '', items: [], evidence: null }] })
    // 입력만으로 답이 나오는 유형이 있으면 그 유형에 필요한 항목만 묻는다.
    expect(answerOf(recipient, type('UNDETERMINED', { checks: [check('INPUT_NEEDED')] })))
      .toMatchObject({ title: '세대 합산 월소득만 입력하면 알 수 있어요', message: '청년 유형에 지원할 수 있는지 바로 알려 드릴게요.', fields: ['HOUSEHOLD_MONTHLY_INCOME'] })
    expect(answerOf(recipient)).toMatchObject({ title: '가족 주택 소유만 입력해 주세요', message: '입력한 조건을 비교한 뒤 공고문에서 자격도 확인해야 해요.', fields: ['FAMILY_OWNS_HOUSE'] })
  })

  it('다른 유형이 맞지 않을 때는 어느 유형 이야기인지 밝힌다', () => {
    const not = type('INELIGIBLE', { key: 'x', label: '고령자' })
    expect(answerOf(type('ELIGIBLE'), not).message).toBe('입력한 조건이 모두 맞는 유형이에요. 최종 자격은 공고문에서 확인해 주세요.')
    expect(answerOf(type('UNDETERMINED', { checks: [check('DIRECT_CHECK_REQUIRED')] }), not).message).toBe('청년 유형은 맞지 않는 조건이 없어요. 남은 조건은 공고문에서 확인해 주세요.')
    expect(answerOf(type('UNDETERMINED', { label: '수급자', qualifications: [{ title: '수급자', body: '', items: [], evidence: null }] }), not).message)
      .toBe('수급자 유형은 입력한 조건이 맞아요. 이 자격에 해당하면 지원할 수 있어요.')
  })

  it('맞지 않는 유형의 남은 입력은 채우라고 하지 않는다', () => {
    expect(answerOf(type('INELIGIBLE', { checks: [check('NOT_SATISFIED', { label: '나이' }), check('INPUT_NEEDED')] })))
      .toMatchObject({ state: 'NOT', title: '이 공고는 내 조건과 맞지 않아요', message: '나이 조건이 맞지 않아요.', fields: [] })
  })

  it('모든 유형이 맞지 않으면 함께 걸리는 조건을 말한다', () => {
    const region = check('NOT_SATISFIED', { id: 'region', label: '거주지역' }); const age = check('NOT_SATISFIED', { id: 'age', label: '나이' })
    expect(answerOf(type('INELIGIBLE', { checks: [region] }), type('INELIGIBLE', { label: '고령자', checks: [region, age] })))
      .toMatchObject({ title: '내 조건에 맞는 유형이 없어요', message: '모든 유형에서 거주지역 조건이 맞지 않아요.' })
    expect(answerOf(type('INELIGIBLE', { checks: [region] }), type('INELIGIBLE', { label: '고령자', checks: [age] })).message).toBe('유형마다 맞지 않는 조건을 확인해 주세요.')
  })

  it('입력으로 알 수 없는 자격이 남으면 지원할 수 있다고 하지 않는다', () => {
    const qualification = { title: '지원대상 한부모가족', body: '', items: [], evidence: null }
    expect(answerOf(type('UNDETERMINED', { qualifications: [qualification] })))
      .toMatchObject({ state: 'QUALIFICATION', message: '입력한 조건이 맞아요. 지원대상 한부모가족에 해당하면 지원할 수 있어요.' })
    expect(answerOf(type('UNDETERMINED', { checks: [check('DIRECT_CHECK_REQUIRED')] }))).toMatchObject({ state: 'CHECK', title: '공고문에서 확인할 조건이 남았어요' })
    expect(answerOf(type('NOT_EVALUATED')).title).toBe('비교한 조건이 없어요')
    expect(answerOf().title).toBe('비교한 조건이 없어요')
  })
})

describe('유형 묶기', () => {
  it('조건과 결과가 같은 선택지는 하나로 묶고 주택형을 모은다', () => {
    const groups = groupTypes(['26A', '26A', '36B'].map((unit, index) => type('ELIGIBLE', { key: `${index}`, units: `행복단지 ${unit}`, regionCodes: ['11110'] })))
    expect(groups).toHaveLength(1)
    expect(groups[0]).toMatchObject({ name: '청년', units: ['26A형', '36B형'], regionCodes: ['11110'] })
  })

  it('이름이 같아도 결과나 조건이 다르면 묶지 않고 주택형으로 가른다', () => {
    const groups = groupTypes([type('INELIGIBLE', { key: 'a', units: '행복단지 26A', checks: [check('NOT_SATISFIED')] }), type('ELIGIBLE', { key: 'b', units: '행복단지 36B' })])
    expect(groups.map((group) => group.name)).toEqual(['청년 36B형', '청년 26A형'])
  })

  it('이름이 신청자격뿐이면 주택형으로 부르고, 주택형도 없으면 받은 이름을 쓴다', () => {
    const units = ['29', '29 (주거약자)', '37'].map((name) => type('UNDETERMINED', { key: name, label: '신청자격', units: `증평송산5단지 국민임대 ${name}`, checks: [check('SATISFIED', { id: name })] }))
    expect(groupTypes(units).map((group) => group.name)).toEqual(['29형', '29형(주거약자)', '37형'])
    expect(groupTypes([type('ELIGIBLE', { label: '신청자격' })])[0].name).toBe('신청자격')
    expect(groupTypes([type('ELIGIBLE', { label: '일반입주자 신청자격' })])[0].name).toBe('일반입주자')
  })

  it('지원할 수 있는 유형을 먼저 두고 같은 결과는 공고 순서를 지킨다', () => {
    const types = [['a', 'INELIGIBLE'], ['b', 'UNDETERMINED'], ['c', 'ELIGIBLE'], ['d', 'INELIGIBLE'], ['e', 'UNDETERMINED']] as const
    expect(groupTypes(types.map(([key, status]) => type(status, { key, label: key }))).map((group) => group.key)).toEqual(['c', 'b', 'e', 'a', 'd'])
  })

  it('입력만 하면 답이 나오는 유형을 자격도 확인해야 하는 유형보다 먼저 둔다', () => {
    const missing = check('INPUT_NEEDED')
    const groups = groupTypes([
      type('UNDETERMINED', { key: 'q', label: '국가유공자', checks: [missing], qualifications: [{ title: '국가유공자', body: '', items: [], evidence: null }] }),
      type('UNDETERMINED', { key: 'n', label: '일반', checks: [missing] }),
    ])
    expect(groups.map((group) => group.name)).toEqual(['일반', '국가유공자'])
  })

  it('주택형 이름 끝에만 형을 붙인다', () => {
    expect(withTypeSuffix('증평송산5단지 국민임대 29 (주거약자)')).toBe('증평송산5단지 국민임대 29형(주거약자)')
    expect(withTypeSuffix('행복단지 26A-1')).toBe('행복단지 26A-1형')
    expect(withTypeSuffix('A-2BL 55BH(주거약자용)')).toBe('A-2BL 55BH형(주거약자용)')
    expect(withTypeSuffix('행복단지 36A형(고령자)')).toBe('행복단지 36A형(고령자)')
    expect(withTypeSuffix('행복단지 전용 36A형')).toBe('행복단지 전용 36A형')
    expect(withTypeSuffix('행복단지 55A1 · 55C(주거약자)')).toBe('행복단지 55A1형 · 55C형(주거약자)')
  })
})

describe('유형 줄과 조건 표시', () => {
  it('펼치지 않아도 상태와 까닭을 적는다', () => {
    expect(summaryOf(type('ELIGIBLE', { units: '26A' }))).toBe('지원 가능 · 26A형')
    const guidance = { kind: 'REQUIRED_CHECK' as const, title: '공고문에서 확인할 자격', body: '', items: [], evidence: null }
    expect(summaryOf(type('ELIGIBLE', { units: '26A', guidances: [guidance] }))).toBe('지원 가능 · 26A형 · 확인할\u00a0것\u00a0있음')
    expect(summaryOf(type('UNDETERMINED', { checks: [check('INPUT_NEEDED')] }))).toBe('입력 필요 · 세대 합산 월소득')
    expect(summaryOf(type('INELIGIBLE', { checks: [check('NOT_SATISFIED', { label: '나이' }), check('INPUT_NEEDED')] }))).toBe('맞지 않음 · 나이')
    // '대학생' 유형의 '대학생' 조건은 묻는 항목 이름으로 적어 까닭으로 읽히게 한다.
    expect(summaryOf(type('INELIGIBLE', { label: '대학생', checks: [check('NOT_SATISFIED', { label: '대학생', fields: ['IS_UNIVERSITY_STUDENT'] })] }))).toBe('맞지 않음 · 대학생 여부')
    expect(summaryOf(type('UNDETERMINED', { checks: [check('DIRECT_CHECK_REQUIRED', { label: '차량 용도' })] }))).toBe('공고문 확인 필요 · 차량 용도')
  })

  it('한 질문이 정하는 항목은 한 가지로 세고 입력 창과 같은 이름으로 부른다', () => {
    const alone: ConditionProfile = { familyDetailsState: 'PROVIDED', facts: {
      FAMILY_TYPE: { state: 'PROVIDED', value: 'UNMARRIED' }, REGISTERED_FAMILY_COUNT: { state: 'PROVIDED', value: 1 } } }
    const groups = groupTypes([
      type('UNDETERMINED', { key: 'a', label: '대학생', checks: [check('INPUT_NEEDED', { fields: ['APPLICANT_ASSETS'] })] }),
      type('UNDETERMINED', { key: 'b', label: '청년', checks: [check('INPUT_NEEDED', { fields: ['FAMILY_TOTAL_ASSETS'] })] }),
    ])
    expect(comparisonAnswer(groups, alone)).toMatchObject({ title: '총자산만 입력하면 알 수 있어요', questions: ['총자산'], fields: ['APPLICANT_ASSETS', 'FAMILY_TOTAL_ASSETS'] })
    expect(comparisonAnswer(groups).questions).toHaveLength(2)
  })

  it('고쳐도 저장되지 않는 항목은 빼고, 자녀가 없다고 답했으면 자녀가 있는지부터 묻는다', () => {
    const profile = (values: Partial<Record<ProfileField, FactValue>>) => ({ familyDetailsState: 'SKIPPED' as const,
      facts: Object.fromEntries(Object.entries(values).map(([field, value]) => [field, { state: 'PROVIDED' as const, value }])) })
    const single = profile({ FAMILY_TYPE: 'UNMARRIED' })
    expect(editableFields(single, ['MARRIAGE_EVENT', 'IS_DUAL_INCOME', 'YOUNGEST_CHILD'])).toEqual([])
    expect(editableFields(single, ['FAMILY_TYPE', 'MARRIAGE_EVENT'])).toEqual(['FAMILY_TYPE'])
    // 건너뛴 가족 정보와 자동차가액은 입력 창이 이어서 묻는다.
    expect(editableFields(single, ['FAMILY_OWNS_HOUSE', 'APPLICANT_CAR_VALUE', 'APPLICANT_ASSETS'])).toEqual(['FAMILY_OWNS_HOUSE', 'APPLICANT_CAR_VALUE', 'APPLICANT_ASSETS'])
    const childless = profile({ FAMILY_TYPE: 'COUPLE_OR_ENGAGED', HAS_CHILDREN_OR_PREGNANCY: false })
    expect(editableFields(childless, ['CHILDREN_COUNT_INCLUDING_FETUS', 'YOUNGEST_CHILD'])).toEqual(['HAS_CHILDREN_OR_PREGNANCY'])
    expect(editableFields(profile({ FAMILY_TYPE: 'SINGLE_PARENT' }), ['YOUNGEST_CHILD'])).toEqual(['YOUNGEST_CHILD'])
  })

  it('확인된 미충족을 미입력보다 먼저 보여준다', () => {
    expect(sortChecks([check('SATISFIED'), check('DIRECT_CHECK_REQUIRED'), check('INPUT_NEEDED'), check('NOT_SATISFIED')]).map((item) => item.status))
      .toEqual(['NOT_SATISFIED', 'INPUT_NEEDED', 'DIRECT_CHECK_REQUIRED', 'SATISFIED'])
  })

  it('같은 쪽을 근거로 하는 조건은 한 번만 적고 쪽 순서로 둔다', () => {
    const at = (page: number, fileName: string | null = null) => ({ page, location: null, fileName })
    const view = type('ELIGIBLE', { checks: [check('SATISFIED', { label: '나이', evidence: at(7) }), check('SATISFIED', { label: '소득', evidence: at(5) }),
      check('SATISFIED', { label: '자산', evidence: at(7) }), check('SATISFIED', { label: '자동차', evidence: at(7, '정정공고.pdf') }), check('SATISFIED', { label: '근거 없음' })] })
    expect(evidenceGroups(view).map(({ evidence, labels }) => [evidence.page, evidence.fileName, labels])).toEqual([
      [5, null, ['소득']], [7, null, ['나이', '자산']], [7, '정정공고.pdf', ['자동차']],
    ])
  })

  it('근거 쪽수와 안내 분류를 보존한다', () => {
    expect(evidenceLabel({ page: 6, location: '소득표', fileName: null })).toBe('6쪽 소득표')
    expect(evidenceLabel({ page: 5, location: null, fileName: null })).toBe('5쪽')
    // PDF 추출 근거의 위치는 데이터 경로라 쪽수만 보인다.
    expect(evidenceLabel({ page: 4, location: 'eligibility.common.requirements[1]', fileName: null })).toBe('4쪽')
    expect(GUIDANCE_KIND_LABEL.APPLICATION_EXCLUSION).toBe('신청 불가능한 특수 경우')
  })

  it('처리 중과 대상 밖을 개인 미충족으로 표시하지 않는다', () => {
    const result = (extra: Partial<ListConditionResult> = {}): ListConditionResult => ({ announcementId: '1', availability: 'AVAILABLE', freshness: 'CURRENT', best: { label: '청년', status: 'ELIGIBLE' }, hasUnconfirmedTypes: false, eligibleInRegion: true, missingInputs: [], ...extra })
    expect(listResultText(result())).toBe('지원할 수 있어요 · 청년')
    expect(listResultText(result({ best: { label: '청년', status: 'UNDETERMINED' } }))).toBe('확인이 더 필요해요 · 청년')
    expect(listResultText(result({ best: { label: '청년', status: 'INELIGIBLE' } }))).toBe('내 조건과 맞지 않아요')
    expect(listResultText(result({ best: { label: '청년', status: 'INELIGIBLE' }, hasUnconfirmedTypes: true }))).toBe('비교한 유형은 맞지 않아요')
    expect(listResultText(result({ freshness: 'RECHECKING' }))).toBe('현재 정보로 다시 확인 중')
    expect(listResultText(result({ availability: 'NOT_STRUCTURED' }))).toBe('아직 비교할 수 없는 공고예요')
    expect(listResultText(result({ availability: 'CANCELLED' }))).toBe('취소된 모집이에요')
  })
})
