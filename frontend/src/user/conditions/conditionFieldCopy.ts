import type { DateEventKind, FamilyType, ProfileField } from './conditionsModel'

export type FieldKind = 'date' | 'region' | 'bool' | 'money' | 'count' | 'months' | 'familyType' | 'dateEvent'
/** 처음 입력의 세 묶음. 묻는 순서와 같다. */
export type StepNumber = 1 | 2 | 3

export interface FieldCopy {
  readonly label: string
  readonly kind: FieldKind
  /** 칸 바로 위에 적는 이름. 날짜는 자릿수를 함께 적는다. 금액은 `moneyLabel`이 정한다. */
  readonly inputLabel?: string
  /** 빈칸에 보일 예시. 금액은 만원 단위 */
  readonly example?: string
  /** "나중에 입력할게요"를 고를 수 있는 항목 */
  readonly skippable?: boolean
  readonly monthly?: boolean
  readonly notApplicableLabel?: string
  /** 0원을 한 번에 고르는 버튼 */
  readonly zeroLabel?: string
  readonly kinds?: readonly (readonly [DateEventKind, string])[]
}

export const FIELD_COPY: Record<ProfileField, FieldCopy> = {
  BIRTH_DATE: { label: '생년월일', kind: 'date', inputLabel: '생년월일 8자리', example: '1996.03.02' },
  RESIDENCE_REGION: { label: '거주지역', kind: 'region' },
  CURRENT_REGION_RESIDENCE_MONTHS: { label: '현재 지역 거주기간', kind: 'months', inputLabel: '이어서 산 기간', skippable: true },
  CURRENT_LEASE_END_DATE: { label: '현재 집 계약 종료일', kind: 'date', inputLabel: '계약 종료일 8자리', example: '2027.03.02', skippable: true, notApplicableLabel: '계약 종료일이 없어요' },
  IS_UNIVERSITY_STUDENT: { label: '대학생 여부', kind: 'bool' },
  IS_JOB_SEEKER: { label: '취업준비생 여부', kind: 'bool' },
  APPLICANT_OWNS_HOUSE: { label: '본인 주택 소유', kind: 'bool', skippable: true },
  APPLICANT_OWNS_CAR: { label: '본인 자동차 소유', kind: 'bool', skippable: true },
  APPLICANT_CAR_VALUE: { label: '본인 차량 가격', kind: 'money', example: '1500', skippable: true },
  APPLICANT_ASSETS: { label: '본인 자산', kind: 'money', example: '3000', skippable: true, zeroLabel: '자산이 없어요' },
  APPLICANT_MONTHLY_INCOME: { label: '본인 월소득', kind: 'money', example: '250', monthly: true, skippable: true, zeroLabel: '소득이 없어요' },
  FAMILY_TYPE: { label: '가족 형태', kind: 'familyType' },
  IS_HOUSEHOLD_SEPARATED: { label: '세대분리 여부', kind: 'bool' },
  PARENTS_MONTHLY_INCOME: { label: '부모님 월소득 합계', kind: 'money', example: '400', monthly: true, skippable: true, zeroLabel: '소득이 없어요' },
  REGISTERED_FAMILY_COUNT: { label: '등본상 가족 수', kind: 'count' },
  MARRIAGE_EVENT: { label: '혼인신고일', kind: 'dateEvent', example: '2023.04.01', skippable: true, kinds: [['REGISTERED', '신고했어요'], ['PLANNED', '신고 예정이에요']] },
  HAS_CHILDREN_OR_PREGNANCY: { label: '자녀·임신 여부', kind: 'bool' },
  CHILDREN_COUNT_INCLUDING_FETUS: { label: '자녀 수', kind: 'count' },
  YOUNGEST_CHILD: { label: '막내 생년월일', kind: 'dateEvent', example: '2024.05.10', skippable: true, kinds: [['BORN', '태어났어요'], ['EXPECTED', '출산 예정이에요']] },
  IS_DUAL_INCOME: { label: '맞벌이 여부', kind: 'bool' },
  FAMILY_OWNS_HOUSE: { label: '가족 주택 소유', kind: 'bool', skippable: true },
  FAMILY_OWNS_CAR: { label: '가족 자동차 소유', kind: 'bool', skippable: true },
  FAMILY_CAR_VALUE: { label: '가족 차량 최고 가격', kind: 'money', example: '1500', skippable: true },
  FAMILY_TOTAL_ASSETS: { label: '가족 총자산', kind: 'money', example: '10000', skippable: true, zeroLabel: '자산이 없어요' },
  HOUSEHOLD_MONTHLY_INCOME: { label: '세대 합산 월소득', kind: 'money', example: '400', monthly: true, skippable: true, zeroLabel: '소득이 없어요' },
}

export const STEP_NAMES: Record<StepNumber, string> = { 1: '본인 정보', 2: '가족', 3: '집·소득·자산' }

export const FAMILY_TYPE_COPY: Record<FamilyType, { readonly label: string; readonly description: string }> = {
  UNMARRIED: { label: '미혼', description: '지금 배우자가 없어요 (이혼·사별 포함)' },
  SINGLE_PARENT: { label: '한부모', description: '혼자 자녀를 키우고 있어요 (미혼모·미혼부 포함)' },
  COUPLE_OR_ENGAGED: { label: '부부·예비부부', description: '혼인신고를 했거나 할 예정이에요' },
}

export const FAMILY_DETAIL_FIELDS: readonly ProfileField[] = ['FAMILY_OWNS_HOUSE', 'FAMILY_OWNS_CAR', 'FAMILY_CAR_VALUE', 'FAMILY_TOTAL_ASSETS']
