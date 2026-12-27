const RENTAL_TYPE_LABELS: Readonly<Record<string, string>> = {
  ETC: '기타 공공임대',
  HAPPY_HOUSING: '행복주택',
  INTEGRATED_PUBLIC_RENTAL: '통합공공임대',
  LONG_TERM_JEONSE: '장기전세',
  NATIONAL_RENTAL: '국민임대',
  PERMANENT_RENTAL: '영구임대',
  PUBLIC_RENTAL: '분양전환 공공임대',
  PUBLIC_RENTAL_50Y: '50년 공공임대',
  PURCHASED_RENTAL: '매입임대',
  REDEVELOPMENT_RENTAL: '재개발임대',
}

const RENTAL_TYPE_DESCRIPTIONS: Readonly<Record<string, string>> = {
  행복주택: '대학생·청년·신혼부부 등에게 시세보다 싸게 빌려주는 집이에요.',
  국민임대: '무주택 저소득층이 시세보다 싸게 30년까지 살 수 있는 집이에요.',
  영구임대: '기초생활수급자 등 형편이 어려운 사람에게 가장 싸게 빌려주는 집이에요.',
  통합공공임대: '영구·국민임대와 행복주택을 하나로 합친 유형이에요. 소득에 따라 임대료가 달라요.',
  장기전세: '월세 없이 전세 보증금만 내고 사는 집이에요. 살 수 있는 기간은 공고마다 달라요.',
  '분양전환 공공임대': '5년이나 10년을 빌려 산 뒤 그 집을 분양받을 수 있어요.',
  '50년 공공임대': '50년 동안 빌려주는 집이에요. 분양받을 수는 없어요.',
  매입임대: '공사가 동네의 다세대주택이나 오피스텔 등을 사서 시세보다 싸게 빌려주는 집이에요.',
  재개발임대: '재개발한 지역에 지은 임대주택이에요.',
}

/** 임대유형 이름만으로는 알기 어려운 뜻을 한 문장으로 풀어 준다. */
export function rentalTypeDescription(label: string | null) {
  return label === null ? null : RENTAL_TYPE_DESCRIPTIONS[label] ?? null
}

export function rentalTypeLabel(value: string | null): string | null {
  return value === null ? null : RENTAL_TYPE_LABELS[value] ?? null
}

/** 장기전세는 보증금만 내므로 월세를 '모름'으로 보이지 않고 아예 뺀다. */
export function hasMonthlyRent(label: string | null) {
  return label !== RENTAL_TYPE_LABELS.LONG_TERM_JEONSE
}
