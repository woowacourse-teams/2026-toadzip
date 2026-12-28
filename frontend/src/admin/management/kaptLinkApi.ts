import { managementResourcePath, requestManagementApi } from './api'
import { isRecord } from './managementContract'

/** 단지와 이어진 K-apt 단지, 그리고 이을 수 있는 K-apt 단지. */
export interface KaptLink {
  readonly version: number
  /** 두꺼비집에 등록된 이 단지의 주소와 세대수 */
  readonly roadAddress: string
  readonly householdCount: number | null
  /** 관리자가 정했으면 true, 주소와 세대수로 자동으로 이으면 false */
  readonly decidedByAdmin: boolean
  readonly linkedKaptCode: string | null
  /** 지금 사용자에게 보이는 관리비 */
  readonly fee: { readonly month: string; readonly commonFeePerArea: number } | null
  readonly candidates: readonly KaptCandidate[]
}

export interface KaptCandidate {
  readonly kaptCode: string
  readonly name: string
  readonly roadAddress: string
  readonly householdCount: number
}

const INVALID = 'K-apt 단지 응답이 올바르지 않습니다.'

export async function loadKaptLink(complexId: string, signal?: AbortSignal): Promise<KaptLink> {
  return parseLink(await requestManagementApi(path(complexId), 'GET', undefined, signal))
}

/** K-apt 단지를 정한다. null이면 맞는 단지가 없는 것으로 정한다. */
export async function decideKaptLink(complexId: string, version: number, kaptCode: string | null) {
  return parseLink(await requestManagementApi(path(complexId), 'PUT', { version, kaptCode }))
}

/** 정한 것을 없애고 자동 연결에 다시 맡긴다. */
export async function followKaptRule(complexId: string, version: number) {
  return parseLink(await requestManagementApi(`${path(complexId)}?version=${version}`, 'DELETE'))
}

function path(complexId: string) {
  return `${managementResourcePath('complexes')}/${complexId}/kapt-link`
}

function parseLink(value: unknown): KaptLink {
  if (!isRecord(value) || typeof value.version !== 'number' || typeof value.roadAddress !== 'string'
    || !isNullable(value.householdCount, 'number') || typeof value.decidedByAdmin !== 'boolean'
    || !isNullable(value.linkedKaptCode, 'string') || !Array.isArray(value.candidates)) throw new Error(INVALID)
  return {
    version: value.version, roadAddress: value.roadAddress, householdCount: value.householdCount as number | null,
    decidedByAdmin: value.decidedByAdmin, linkedKaptCode: value.linkedKaptCode as string | null,
    fee: parseFee(value.fee), candidates: value.candidates.map(parseCandidate),
  }
}

function parseFee(value: unknown): KaptLink['fee'] {
  if (value === null) return null
  if (!isRecord(value) || typeof value.month !== 'string' || typeof value.commonFeePerArea !== 'number') throw new Error(INVALID)
  return { month: value.month, commonFeePerArea: value.commonFeePerArea }
}

function parseCandidate(value: unknown): KaptCandidate {
  if (!isRecord(value) || typeof value.kaptCode !== 'string' || typeof value.name !== 'string'
    || typeof value.roadAddress !== 'string' || typeof value.householdCount !== 'number') throw new Error(INVALID)
  return { kaptCode: value.kaptCode, name: value.name, roadAddress: value.roadAddress, householdCount: value.householdCount }
}

function isNullable(value: unknown, type: 'number' | 'string') {
  return value === null || typeof value === type
}
