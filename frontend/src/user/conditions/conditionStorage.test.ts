import { afterEach, describe, expect, it } from 'vitest'
import { emptyDraft, setAnswer } from './conditionDraft'
import {
  clearMemberDraft,
  loadMemberDraft,
  markNudgeShown,
  nudgeShownThisVisit,
  nudgeSnoozed,
  hasLoginHandoff,
  saveLoginHandoff,
  saveMemberDraft,
  snoozeNudge,
  takeLoginHandoff,
} from './conditionStorage'

const draft = setAnswer(emptyDraft(), 'BIRTH_DATE', '1996-03-02')
const at = (iso: string) => new Date(iso)

afterEach(() => { sessionStorage.clear(); localStorage.clear() })

describe('login handoff', () => {
  it('hands a guest draft over once within 30 minutes', () => {
    saveLoginHandoff({ draft, origin: 'detail', announcementId: '12' }, at('2026-11-06T00:00:00Z'))
    expect(takeLoginHandoff(at('2026-11-06T00:29:00Z'))).toEqual({ draft, origin: 'detail', announcementId: '12' })
    expect(takeLoginHandoff(at('2026-11-06T00:29:00Z'))).toBeNull()
  })

  it('asks a couple again when an older draft counted only the applicant', () => {
    const couple = setAnswer(setAnswer(draft, 'FAMILY_TYPE', 'COUPLE_OR_ENGAGED'), 'REGISTERED_FAMILY_COUNT', 1)
    saveLoginHandoff({ draft: couple, origin: 'list', announcementId: null })
    saveMemberDraft('7', { draft: couple, step: 3 })
    const recounted = setAnswer(couple, 'REGISTERED_FAMILY_COUNT', undefined)
    expect(takeLoginHandoff()?.draft).toEqual(recounted)
    expect(loadMemberDraft('7')?.draft).toEqual(recounted)
    const alone = setAnswer(couple, 'FAMILY_TYPE', 'UNMARRIED')
    saveMemberDraft('7', { draft: alone, step: 3 })
    expect(loadMemberDraft('7')?.draft).toEqual(alone)
  })

  it('ignores an expired or malformed login handoff', () => {
    saveLoginHandoff({ draft, origin: 'list', announcementId: null }, at('2026-11-06T00:00:00Z'))
    expect(hasLoginHandoff(at('2026-11-06T00:29:00Z'))).toBe(true)
    expect(hasLoginHandoff(at('2026-11-06T00:31:00Z'))).toBe(false)
    expect(takeLoginHandoff(at('2026-11-06T00:31:00Z'))).toBeNull()
    sessionStorage.setItem('toadzip:condition-handoff', '{"draft":{"answers":3},"origin":"detail","expiresAt":9999999999999}')
    expect(takeLoginHandoff()).toBeNull()
    sessionStorage.setItem('toadzip:condition-handoff', 'not json')
    expect(takeLoginHandoff()).toBeNull()
  })
})

describe('member draft', () => {
  it('keeps a member first draft for 7 days per user', () => {
    saveMemberDraft('7', { draft, step: 2 }, at('2026-11-06T00:00:00Z'))
    expect(loadMemberDraft('7', at('2026-11-12T23:00:00Z'))).toEqual({ draft, step: 2 })
    expect(loadMemberDraft('8', at('2026-11-07T00:00:00Z'))).toBeNull()
    expect(loadMemberDraft('7', at('2026-11-13T01:00:00Z'))).toBeNull()
  })

  it('clears the member draft', () => {
    saveMemberDraft('7', { draft, step: 1 })
    clearMemberDraft('7')
    expect(loadMemberDraft('7')).toBeNull()
  })
})

describe('visit flags', () => {
  it('remembers the nudge for this visit and snoozes it for 7 days', () => {
    expect(nudgeShownThisVisit()).toBe(false)
    markNudgeShown()
    expect(nudgeShownThisVisit()).toBe(true)
    snoozeNudge(at('2026-11-06T00:00:00Z'))
    expect(nudgeSnoozed(at('2026-11-12T00:00:00Z'))).toBe(true)
    expect(nudgeSnoozed(at('2026-11-14T00:00:00Z'))).toBe(false)
  })
})
