import { lookupAddresses, type AddressCandidate } from '../announcement-pdf/addressLookupApi'

/** problem은 주소를 검색하지 못한 까닭이다. */
export type FoundAddresses = { addresses: AddressCandidate[]; problem?: string }

export async function findAddress(keyword: string, pnu: string | null, signal?: AbortSignal): Promise<FoundAddresses> {
  try {
    return { addresses: await lookupAddresses(keyword, signal, pnu ?? '') }
  } catch (cause) {
    return { addresses: [], problem: cause instanceof Error ? cause.message : '주소를 검색하지 못했습니다.' }
  }
}
