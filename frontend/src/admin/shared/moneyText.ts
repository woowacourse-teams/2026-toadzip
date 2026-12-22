/** 금액 글자열에 세 자리마다 쉼표를 넣는다. 18자리 금액도 그대로 두려고 숫자로 바꾸지 않으며, 숫자가 아닌 글자가 있으면 손대지 않는다. */
export const withCommas = (value: string) => /^\d+$/.test(value) ? value.replace(/\B(?=(\d{3})+$)/g, ',') : value
/** 입력한 금액에서 쉼표와 공백을 뺀다. */
export const withoutCommas = (value: string) => value.replace(/[,\s]/g, '')
