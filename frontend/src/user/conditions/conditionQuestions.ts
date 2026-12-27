import { asksHousehold } from './conditionAnswers'
import { isCouple, livesAlone, type ConditionDraft, type Question } from './conditionDraft'

export interface QuestionCopy {
  /** 입력한 내용을 모아 볼 때의 이름 */
  readonly label: string
  readonly title: string
  /** 답하는 데 필요한 기준이나 묻는 이유 */
  readonly help?: string
  /** 고른 뒤에도 공고에서 따로 확인할 것 */
  readonly note?: string
}

const CHECK_HOUSE = '분양권·입주권을 집으로 보는지는 공고마다 달라요.'
const ASSETS = '부동산·자동차·예금·주식을 더하고 빚을 뺀 금액이에요. 대략 적어도 돼요.'

const COPY: Record<Question, QuestionCopy> = {
  BIRTH_DATE: { label: '생년월일', title: '생년월일을 알려 주세요', help: '청년·고령자처럼 나이로 나뉘는 집이 많아요.' },
  RESIDENCE_REGION: { label: '거주지역', title: '지금 어디에 살고 있나요?', help: '주민등록 주소 기준이에요. 그 지역에 사는 사람만 받는 공고가 있어요.' },
  IS_UNIVERSITY_STUDENT: { label: '대학생·취업준비생', title: '대학생이거나 취업을 준비하고 있나요?', help: '두 경우에 따로 신청할 수 있는 집이 있어요.' },
  FAMILY_TYPE: { label: '가족 형태', title: '가족 형태를 골라 주세요', help: '신혼부부와 한부모가족에게 따로 주는 집이 있어요.', note: '한부모를 골라도 법정 지원대상 한부모가족 자격은 공고에서 따로 확인해요.' },
  MARRIAGE_EVENT: { label: '혼인신고일', title: '혼인신고일을 알려 주세요', help: '신혼부부인지는 혼인신고일로 따져요.' },
  CHILDREN_COUNT_INCLUDING_FETUS: { label: '자녀 수', title: '자녀는 몇 명인가요?', help: '배 속의 아이도 함께 세어 주세요.' },
  YOUNGEST_CHILD: { label: '막내 생년월일', title: '막내의 생년월일을 알려 주세요', help: '어린 자녀가 있는 가족에게 따로 주는 집이 있어요.' },
  REGISTERED_FAMILY_COUNT: { label: '가족 수', title: '등본에 함께 있는 가족은 몇 명인가요?', help: '나를 포함하고 배 속의 아이는 빼 주세요. 소득 기준이 가족 수에 따라 달라져요.' },
  FAMILY_OWNS_HOUSE: { label: '주택', title: '집을 가진 가족이 있나요?', help: '나와 등본에 함께 있는 가족 기준이에요.', note: CHECK_HOUSE },
  FAMILY_OWNS_CAR: { label: '자동차', title: '자동차를 가진 가족이 있나요?', help: '나와 등본에 함께 있는 가족 기준이에요.' },
  FAMILY_CAR_VALUE: { label: '가족 차량 최고 가격', title: '가장 비싼 자동차는 얼마인가요?', help: '가족의 자동차가 여러 대라면 가장 비싼 한 대만 적어 주세요.' },
  IS_DUAL_INCOME: { label: '맞벌이', title: '부부가 모두 소득이 있나요?', help: '맞벌이에게 소득 기준을 더 높게 두는 공고가 있어요.' },
  HOUSEHOLD_MONTHLY_INCOME: { label: '세대 합산 월소득', title: '가족의 한 달 소득은 모두 얼마인가요?', help: '나와 등본에 함께 있는 가족의 세금 떼기 전 금액을 더해 주세요.' },
  FAMILY_TOTAL_ASSETS: { label: '가족 총자산', title: '가족의 자산은 모두 얼마인가요?', help: `나와 등본에 함께 있는 가족의 ${ASSETS}` },
  CURRENT_REGION_RESIDENCE_MONTHS: { label: '현재 지역 거주기간', title: '지금 사는 지역에서 얼마나 살았나요?', help: '그 지역에 이어서 산 기간이에요. 지금 집에서 산 기간과는 달라요.' },
  CURRENT_LEASE_END_DATE: { label: '현재 집 계약 종료일', title: '지금 사는 집의 계약은 언제 끝나나요?' },
  APPLICANT_CAR_VALUE: { label: '본인 차량 가격', title: '내 자동차는 얼마인가요?', help: '여러 대라면 가장 비싼 한 대만 적어 주세요.' },
  APPLICANT_ASSETS: { label: '본인 자산', title: '내 자산은 모두 얼마인가요?', help: ASSETS },
  APPLICANT_MONTHLY_INCOME: { label: '본인 월소득', title: '내 한 달 소득은 얼마인가요?', help: '세금 떼기 전 금액이에요.' },
  IS_HOUSEHOLD_SEPARATED: { label: '세대분리 여부', title: '부모님과 등본이 따로인가요?', help: '세대주인지와는 달라요.' },
  PARENTS_MONTHLY_INCOME: { label: '부모님 월소득 합계', title: '부모님의 한 달 소득은 모두 얼마인가요?', help: '세금 떼기 전 금액이에요. 소득이 없는 대학생은 부모님 소득으로 비교하는 공고가 있어요.' },
}

/** 등본에 혼자이면 가족이라고 묻지 않는다. */
const ALONE: Partial<Record<Question, QuestionCopy>> = {
  FAMILY_OWNS_HOUSE: { label: '주택', title: '내 이름으로 된 집이 있나요?', help: '집이 없는 사람만 신청할 수 있는 공고가 많아요.', note: CHECK_HOUSE },
  FAMILY_OWNS_CAR: { label: '자동차', title: '내 이름으로 된 자동차가 있나요?', help: '자동차 가격에 기준을 두는 공고가 많아요.' },
  FAMILY_CAR_VALUE: { label: '차량 가격', title: '자동차는 얼마인가요?', help: '여러 대라면 가장 비싼 한 대만 적어 주세요.' },
  HOUSEHOLD_MONTHLY_INCOME: { label: '월소득', title: '한 달 소득은 얼마인가요?', help: '세금 떼기 전 금액이에요.' },
  FAMILY_TOTAL_ASSETS: { label: '총자산', title: '자산은 모두 얼마인가요?', help: ASSETS },
}

/** 배우자는 등본이 달라도 함께 본다. 모집공고문의 세대구성원 기준이다. */
const COUPLE: Partial<Record<Question, Partial<QuestionCopy>>> = {
  REGISTERED_FAMILY_COUNT: {
    title: '배우자까지 가족은 모두 몇 명인가요?',
    help: '나와 배우자, 등본에 함께 있는 가족을 세어 주세요. 배우자와 등본이 다르면 배우자와 그 등본에 있는 자녀도 넣고, 배 속의 아이는 빼 주세요.',
  },
  FAMILY_OWNS_HOUSE: { help: '나와 배우자, 등본에 함께 있는 가족 기준이에요. 배우자는 등본이 달라도 넣어 주세요.' },
  FAMILY_OWNS_CAR: { help: '나와 배우자, 등본에 함께 있는 가족 기준이에요. 배우자는 등본이 달라도 넣어 주세요.' },
  HOUSEHOLD_MONTHLY_INCOME: { help: '나와 배우자, 등본에 함께 있는 가족의 세금 떼기 전 금액을 더해 주세요.' },
  FAMILY_TOTAL_ASSETS: { help: `나와 배우자, 등본에 함께 있는 가족의 ${ASSETS}` },
}

/** 금액 칸 바로 위에 적는 이름. 휴대폰 자판에 밀려 질문이 안 보여도 누구의 무엇인지 알 수 있게 적는다. */
export function moneyLabel(question: Question, draft: ConditionDraft, yearly: boolean): string {
  const family = asksHousehold(question) && !livesAlone(draft)
  if (question === 'FAMILY_CAR_VALUE' || question === 'APPLICANT_CAR_VALUE') return family ? '가장 비싼 자동차 가격' : '내 자동차 가격'
  const who = question === 'PARENTS_MONTHLY_INCOME' ? '부모님' : family ? '가족' : '내'
  if (question === 'FAMILY_TOTAL_ASSETS' || question === 'APPLICANT_ASSETS') return `${who} 자산 합계`
  return `${who} ${yearly ? '연봉' : '한 달 소득'}${who === '내' ? '' : ' 합계'}`
}

export function questionCopy(question: Question, draft: ConditionDraft): QuestionCopy {
  const couple = isCouple(draft) ? COUPLE[question] : undefined
  if (couple) return { ...COPY[question], ...couple }
  return (livesAlone(draft) ? ALONE[question] : undefined) ?? COPY[question]
}
