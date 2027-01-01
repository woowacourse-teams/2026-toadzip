import { describe, expect, it } from 'vitest'
import { daegu, extractionOf, gwangjuLinked, savedSheet, scenario, sheetResponse, workspaceOf } from './fixtures/workspace'
import type { TargetGroup } from '../supply/targetGroups'
import fixtures from './fixtures/scenarios.json'
import { applyComplexLink } from './complexLookup'
import { readExtraction, type Extraction } from './extraction'
import { complexLinkWarnings, assembledSheet, assembleReview, chooseCellValue, complexGroups, complexKey, createReview, decideComplex, editCell, extractedBlockReason, foreignCharacters, housingTypePrice, needsComplex, pendingCell, pendingChanges, pendingItems, pendingJumpTarget, pendingSummary, rebaseReview,
  otherComplexes, remapSchedule, removedHousingTypes, ReviewError, serverFieldError, shownDateTime, targetName, validCellValue, type Cell, type Review } from './review'

const evidence = { reason: '공고문과 대조', sourceUrl: 'https://example.com/notice', sourcePage: '4' }
/** 이 공고문을 이미 반영해 단지에 연결된 지금 공급표 */
const linked = (id: number, name: string) => (extracted: Extraction) => savedSheet(extracted, { id, name })
const hansvilleLinked = linked(3055, '익산한스빌'), gongjuLinked = linked(2467, '공주옥룡1')
const cellOf = <T extends { field: string }>(cells: T[], field: string) => cells.find(cell => cell.field === field)!
/** 단지 정하기에서 PDF 단지를 고른 검토 */
function choose(review: Review, key: string, housingComplexId: number, candidates = review.rows[0].candidates) {
  return decideComplex(review, key, { ...review.complexes[key], housingComplexId, housingComplexName: key, supplyPnu: '1111010100', category: 'RESUPPLY', chosen: true }, candidates)
}

describe('공고 공급표 검토', () => {
  it('신청 조건을 지운 공급대상은 조건 없이 저장한다', () => {
    const { review, workspace } = scenario('hansville', undefined, hansvilleLinked)
    for (const before of [null, '무주택세대구성원']) {
      const labels = review.labels.map(entry => ({ ...entry, cells: entry.cells.map(cell => cell.field === 'applicationCondition' ? editCell({ ...cell, before }, '') : cell) }))
      expect(assembledSheet({ ...review, labels }, workspace).targets.map(target => target.applicationCondition)).toEqual([''])
    }
  })
  it('PDF 주택형은 같은 단지·이름의 지금 주택형과 짝지어 그 키로 저장하고, 짝이 없으면 새 주택형으로 더하며 단지를 정하게 한다', () => {
    const { review, workspace } = scenario('hansville', undefined, hansvilleLinked)
    expect(review.rows.map(row => [row.key, row.existing?.id])).toEqual([['row:1', 1], ['row:2', 2]])
    expect(review.rows.map(row => cellOf(row.cells, 'name').state)).toEqual(['same', 'same'])
    expect(needsComplex(review, 0)).toBe(false)
    const sheet = assembledSheet(review, workspace)
    expect([sheet.housingTypes.map(type => [type.key, type.id, type.housingComplexId]), sheet.targets.map(target => target.key), sheet.cells.map(cell => cell.key)])
      .toEqual([[['row:1', 1, 3055], ['row:2', 2, 3055]], ['target:1'], ['cell:1', 'cell:2']])
    expect(removedHousingTypes(review, workspace)).toEqual([])

    // 지금 공급표의 '아파트'는 PDF 주택형과 이름이 달라 짝짓지 않는다. PDF 주택형은 새로 더하고 단지를 정해야 저장된다.
    const fresh = scenario('hansville')
    expect(fresh.review.rows.map(row => [row.key, row.existing])).toEqual([['new:t0', null], ['new:t1', null]])
    expect(needsComplex(fresh.review, 0)).toBe(true)
    expect(() => assembleReview(fresh.review, fresh.workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'row:0' }))
    const chosen = choose(fresh.review, '익산한스빌', 3055, fresh.housing[3055])
    expect(needsComplex(chosen, 1)).toBe(false)
    expect(assembledSheet(chosen, fresh.workspace).housingTypes.map(type => [type.key, type.id, type.housingComplexId])).toEqual([['new:t0', null, 3055], ['new:t1', null, 3055]])
  })

  it('이름이 다른 단지에 직접 연결하면 그 단지의 같은 주택형과 짝지어 지우고 새로 더하지 않고, 단지를 다시 고르면 짝을 푼다', () => {
    // 공고문은 '익산한스빌', 지금 공급표는 '한스빌1차'로 적었고 관리자가 전용면적을 고쳐 두었다.
    const { review, workspace, housing } = scenario('hansville', undefined, extracted => {
      const sheet = hansvilleLinked(extracted)
      sheet.housingTypes = sheet.housingTypes.map(type => ({ ...type, complexName: '한스빌1차' }))
      sheet.housingTypes[0] = { ...sheet.housingTypes[0], exclusiveArea: 26.6, adminModified: true }
      return sheet
    })
    const link = (current: Review, id: number) => applyComplexLink(current, workspace, '익산한스빌', { id, name: '고른 단지', created: false, pnu: '1111010100', housingTypes: [] })
    const paired = (current: Review) => current.rows.map(row => row.existing?.id ?? null)
    expect([paired(review), removedHousingTypes(review, workspace).length]).toEqual([[null, null], 2])
    review.rows[1].cells = review.rows[1].cells.map(cell => cell.field === 'supplyArea' ? editCell(cell, '61.5') : cell)

    const chosen = link(review, 3055)
    for (const current of [chosen, rebaseReview(chosen, workspace, housing)]) {
      expect([paired(current), removedHousingTypes(current, workspace)]).toEqual([[1, 2], []])
      expect(cellOf(current.rows[0].cells, 'exclusiveArea')).toMatchObject({ state: 'confirm', before: 26.6 })
      expect(assembledSheet(current, workspace).housingTypes.map(type => [type.id, type.housingComplexId, type.supplyArea])).toEqual([[1, 3055, expect.any(Number)], [2, 3055, 61.5]])
    }
    expect(paired(link(chosen, 99))).toEqual([null, null])
  })

  it.each([['다른', undefined], ['없는', null], ['같은', 11_000_000]])('단지를 연결하기 전에 고른 답으로 연결 뒤 나타난 관리자 수정값을 덮거나 확인 없이 남기지 않고, 관리자가 고치지 않은 값에는 그 답을 지킨다(공고문 보증금이 %s 경우)', (_, pdfDeposit) => {
    const extraction = structuredClone(fixtures.hansville.extraction)
    if (pdfDeposit !== undefined) extraction.data.supplySheet.leaseTerms.forEach(lease => { (lease as { rentalDeposit: number | null }).rentalDeposit = pdfDeposit })
    const { review, workspace, housing } = scenario('hansville', extraction, extracted => {
      const sheet = hansvilleLinked(extracted)
      sheet.housingTypes = sheet.housingTypes.map((type, at) => ({ ...type, complexName: '한스빌1차', exclusiveArea: type.exclusiveArea! + 0.08, adminModified: at === 0 }))
      return { ...sheet, quotas: sheet.quotas.map(quota => ({ ...quota, count: quota.count + 5, adminModified: true })),
        leaseTerms: sheet.leaseTerms.map(lease => ({ ...lease, rentalDeposit: '11000000', adminModified: true })) }
    })
    const typed: Record<string, string> = { exclusiveArea: '30.5', rentalDeposit: '9000000', count: '7' }, stored = workspace.supply.sheet
    const pdfArea = cellOf(review.rows[1].cells, 'exclusiveArea').value
    for (const mode of ['extracted', 'keep', 'manual'] as const) {
      const answer = (cell: Cell) => !typed[cell.field] ? cell : mode === 'manual' ? editCell(cell, typed[cell.field]) : chooseCellValue(cell, mode)
      const answered = { ...review, shared: review.shared.map(entry => ({ ...entry, cell: answer(entry.cell) })),
        rows: review.rows.map(row => ({ ...row, cells: row.cells.map(cell => cell.field === 'count' ? cell : answer(cell)), targets: row.targets.map(target => ({ ...target, cells: target.cells.map(answer) })) })) }
      const linked = applyComplexLink(answered, workspace, '익산한스빌', { id: 3055, name: '고른 단지', created: false, pnu: '1111010100', housingTypes: [] })
      // 앞 판에서 임시저장한 검토는 짝짓지 않은 채 답만 남아 있다.
      const unpaired = { ...linked, rows: answered.rows, shared: answered.shared }
      for (const current of [linked, rebaseReview(linked, workspace, housing), rebaseReview(unpaired, workspace, housing)]) {
        const [first, second] = current.rows, sheet = assembledSheet(current, workspace)
        expect([first.existing?.id, second.existing?.id]).toEqual([1, 2])
        expect([cellOf(first.cells, 'exclusiveArea'), current.shared[0].cell].map(pendingCell)).toEqual([true, true])
        // 공고문 값이 지금 값과 같으면 직접 적은 다른 금액만 다시 묻는다.
        const asked = pdfDeposit !== 11_000_000 || mode === 'manual'
        expect([first, second].map(row => pendingCell(cellOf(row.targets[0].cells, 'rentalDeposit')))).toEqual([asked, asked])
        // 관리자가 고치지 않은 값에는 고른 답을 쓰되, 비워 두기는 거절한 공고문 값으로 바꾸지 않고 다시 묻는다.
        expect(pendingCell(cellOf(second.cells, 'exclusiveArea'))).toBe(mode === 'keep')
        expect(sheet.housingTypes.map(type => type.exclusiveArea)).toEqual([stored.housingTypes[0].exclusiveArea, mode === 'manual' ? 30.5 : mode === 'keep' ? stored.housingTypes[1].exclusiveArea : pdfArea])
        expect(sheet.leaseTerms.map(lease => lease.rentalDeposit)).toEqual(stored.leaseTerms.map(lease => lease.rentalDeposit))
        expect(sheet.quotas.map(quota => quota.count)).toEqual(stored.quotas.map(quota => quota.count))
      }
      // 주택형이 없는 다른 단지로 바꾸면 처음 고른 답으로 돌아간다.
      const moved = applyComplexLink(linked, workspace, '익산한스빌', { id: 99, name: '다른 단지', created: false, pnu: '1111010100', housingTypes: [] })
      const answers = (current: Review) => current.rows.map(row => { const { mode, value, reviewed, selected } = cellOf(row.cells, 'exclusiveArea'); return { mode, value, reviewed, selected } })
      expect(answers(moved)).toEqual(answers(answered))
    }
  })

  it('관리자가 고친 값과 PDF 값이 다르면 확인 필요로 두고 기본은 지금 값을 지키며, PDF 값을 고르면 그 값을 저장한다', () => {
    const { review, workspace } = scenario('hansville', undefined, extracted => {
      const sheet = hansvilleLinked(extracted)
      sheet.housingTypes[0] = { ...sheet.housingTypes[0], exclusiveArea: 26.6, adminModified: true }
      return sheet
    })
    const area = cellOf(review.rows[0].cells, 'exclusiveArea')
    expect(area).toMatchObject({ state: 'confirm', selected: false, mode: 'keep', before: 26.6 })
    expect(area.note).toContain('관리자가 직접 고친 값')
    expect(pendingItems(review).map(item => item.id)).toContain('cell:housingTypes[0].exclusiveArea')
    expect(assembledSheet(review, workspace).housingTypes[0].exclusiveArea).toBe(26.6)
    review.rows[0].cells = review.rows[0].cells.map(cell => cell.field === 'exclusiveArea' ? chooseCellValue(cell, 'extracted') : cell)
    expect(assembledSheet(review, workspace).housingTypes[0].exclusiveArea).toBe(26.5195)
  })

  it('지금 값과 다른 대상별 임대조건은 PDF 값으로 바꾸고, 지금 값 유지를 고르면 그 칸의 임대조건만 지금 값으로 저장한다', () => {
    const { review, workspace } = scenario('hansville', undefined, extracted => {
      const sheet = hansvilleLinked(extracted)
      sheet.leaseTerms[0] = { ...sheet.leaseTerms[0], rentalDeposit: '4000000' }
      return sheet
    })
    const deposit = cellOf(review.rows[0].targets[0].cells, 'rentalDeposit')
    expect(deposit).toMatchObject({ state: 'changed', before: '4000000', value: '4076000', selected: true })
    const leaseOf = (cell: string) => assembledSheet(review, workspace).leaseTerms.find(lease => lease.members.includes(cell))!.rentalDeposit
    expect([leaseOf('cell:1'), leaseOf('cell:2')]).toEqual(['4076000', '4076000'])
    review.rows[0].targets[0].cells = review.rows[0].targets[0].cells.map(cell => cell.field === 'rentalDeposit' ? chooseCellValue(cell, 'keep') : cell)
    expect([leaseOf('cell:1'), leaseOf('cell:2')]).toEqual(['4000000', '4076000'])
  })

  it('주택타입 가격은 대상별 금액이 달라도 이름이 일반인 대상, 없으면 분류가 일반·나군인 대상이 하나뿐일 때 그 대상으로 정하고, 여럿이거나 없으면 지금 값을 유지한다', () => {
    const { review } = gongjuFirst()
    // 지금 값을 모르는 주택타입(unknown)이면 고르지 않으므로 current를 undefined로 둔다. 대상은 가군(첫째)·나군(둘째), 금액은 서로 다르다.
    const proposed = (groups: [TargetGroup[], TargetGroup[]], label?: string) => {
      const next = structuredClone(review)
      next.labels[0].groups = groups[0]; next.labels[1].groups = groups[1]
      if (label) next.labels[1].cells = next.labels[1].cells.map(cell => cell.field === 'label' ? { ...cell, value: label } : cell)
      const price = housingTypePrice(next, 0, undefined)
      return price.chosen === null ? null : price.options[price.chosen].label
    }
    expect(housingTypePrice(review, 0, undefined).options.map(option => option.deposit)).toEqual([2520000, 3420000])
    expect(proposed([['GA_CLASS'], ['NA_CLASS']])).toBe('나군 (일반 등)')
    expect(pendingSummary([{ id: 'price:0', section: 'supply' }])).toBe('단지 화면 가격')
    expect(proposed([['GENERAL'], ['GA_CLASS']])).toBe('가군 (생계·의료급여수급자 등)')
    expect(proposed([['GENERAL'], ['GENERAL']])).toBeNull()
    expect(proposed([['GA_CLASS'], ['YOUTH']])).toBeNull()
    // 이름이 '일반'인 대상이 있으면 분류보다 그 이름이 먼저다.
    expect(proposed([['GENERAL'], ['GA_CLASS']], '일반')).toBe('일반')
    expect(proposed([['GA_CLASS'], ['NA_CLASS']], '일반')).toBe('일반')
  })

  it('한스빌 26A·26B가 일반 모집 170을 함께 쓰면 함께 쓰는 수 하나로 검토하고, 주택형·대상만의 모집수는 따로 두지 않는다', () => {
    const { review, workspace, housing } = scenario('hansville')
    expect(review.shared.map(entry => [entry.quota, entry.cell.label, entry.cell.value])).toEqual([[0, '26A·26B 일반 함께 모집', 170]])
    expect(review.rows.map(row => cellOf(row.cells, 'count').state)).toEqual(['notApplicable', 'notApplicable'])
    expect(review.rows.map(row => cellOf(row.targets[0].cells, 'winner').state)).toEqual(['notApplicable', 'notApplicable'])
    const chosen = choose(review, '익산한스빌', 3055, housing[3055])
    expect(assembledSheet(chosen, workspace).quotas).toEqual([expect.objectContaining({ kind: 'WINNER', count: 170, members: ['new:c0', 'new:c1'] })])
    chosen.shared[0] = { ...chosen.shared[0], cell: editCell(chosen.shared[0].cell, '180') }
    expect(assembledSheet(chosen, workspace).quotas.map(quota => [quota.count, quota.members])).toEqual([[180, ['new:c0', 'new:c1']]])
  })

  it('지금 공급대상과 소득 유무 표기만 다른 PDF 대상은 그 대상과 짝지어 대상·칸 ID를 지키고 지금 표기를 저장한다', () => {
    const { review, workspace } = scenario('gwangju', undefined, extracted => {
      const sheet = savedSheet(extracted, { id: 9, name: '광주' })
      return { ...sheet, targets: sheet.targets.map(target => target.label === '청년 소득(×)' ? { ...target, label: '청년(소득 없음)' } : target) }
    })
    const current = workspace.supply.sheet, target = current.targets.find(item => item.label === '청년(소득 없음)')!
    const cells = current.cells.filter(cell => cell.target === target.key).map(cell => [cell.key, cell.id])
    expect(cells.length).toBeGreaterThan(1)
    const sheet = assembledSheet(review, workspace)
    expect(sheet.targets.find(item => item.key === target.key)).toMatchObject({ id: target.id, label: '청년(소득 없음)' })
    expect(sheet.targets.filter(item => item.label === '청년 소득(×)')).toEqual([])
    expect(sheet.cells.filter(cell => cell.target === target.key && cell.id !== null).map(cell => [cell.key, cell.id])).toEqual(cells)
  })

  it('워커가 대상 구분 없는 칸에 더한 근거 없는 전체 대상은 이름을 고르지 않아도 저장되고, LH가 조건을 붙여 둔 전체 대상과 짝지어 대상·칸 ID를 지킨다', () => {
    const extraction = structuredClone(fixtures.hansville.extraction) as typeof fixtures.hansville.extraction & { data: { supplySheet: { targets: unknown[]; cells: unknown[] } } }
    extraction.data.supplySheet.targets.push({ key: 't1', label: '전체', applicationCondition: null })
    extraction.data.supplySheet.cells.push({ housingType: 'h0', target: 't1' }, { housingType: 'h1', target: 't1' })
    const lh = scenario('hansville', extraction, extracted => {
      const sheet = savedSheet(extracted, { id: 9, name: '한스빌' })
      return { ...sheet, targets: sheet.targets.map(target => target.label === '전체' ? { ...target, applicationCondition: '공고문 참조' } : target) }
    })
    const everyone = lh.workspace.supply.sheet.targets.find(target => target.label === '전체')!
    const cells = lh.workspace.supply.sheet.cells.filter(cell => cell.target === everyone.key).map(cell => [cell.key, cell.id])
    const sheet = assembledSheet(lh.review, lh.workspace)
    expect(sheet.targets.filter(target => target.label === '전체').map(target => [target.key, target.id, target.applicationCondition])).toEqual([[everyone.key, everyone.id, '공고문 참조']])
    expect(sheet.cells.filter(cell => cell.target === everyone.key).map(cell => [cell.key, cell.id])).toEqual(cells)

    const fresh = scenario('hansville', extraction, extracted => {
      const sheet = hansvilleLinked(extracted), kept = sheet.targets.filter(target => target.label !== '전체').map(target => target.key)
      return { ...sheet, targets: sheet.targets.filter(target => kept.includes(target.key)), cells: sheet.cells.filter(cell => kept.includes(cell.target)),
        quotas: [], leaseTerms: [] }
    })
    expect(assembledSheet(fresh.review, fresh.workspace).targets.map(target => [target.id, target.label, target.applicationCondition])).toEqual([[1, '일반', ''], [null, '전체', '']])
    // 시스템이 만든 '전체' 대상의 이름은 사람이 확인할 일이 아니라 확인 필요로 세지 않는다.
    const everyoneLabel = fresh.review.labels.map(entry => cellOf(entry.cells, 'label')).find(cell => cell.value === '전체')!
    expect(pendingCell(everyoneLabel)).toBe(false)
    expect(pendingItems(fresh.review).map(item => item.id).filter(id => id.startsWith('target:'))).toEqual([])
  })

  it('지금 공급표에 조건이 다른 전체 대상이 둘이면 워커가 더한 전체는 조건 없는 전체와 짝짓고, 화면이 보인 기존 칸과 저장한 칸이 같다', () => {
    const extraction = structuredClone(fixtures.hansville.extraction) as typeof fixtures.hansville.extraction & { data: { supplySheet: { targets: unknown[]; cells: unknown[] } } }
    extraction.data.supplySheet.targets.push({ key: 't1', label: '전체', applicationCondition: null })
    extraction.data.supplySheet.cells.push({ housingType: 'h0', target: 't1' }, { housingType: 'h1', target: 't1' })
    // LH 정제는 금액 있는 단일 줄을 '전체|공고문 참조'로, 금액 없는 줄을 조건 없는 '전체'로 쓴다. 26A는 앞의 것, 26B는 뒤의 것이다.
    const { review, workspace } = scenario('hansville', extraction, extracted => {
      const sheet = hansvilleLinked(extracted)
      return { ...sheet, targets: [...sheet.targets, { key: 'target:9', id: 9, label: '전체', applicationCondition: '공고문 참조', groups: [], displayOrder: 2 }],
        cells: sheet.cells.map(cell => cell.key === 'cell:3' ? { ...cell, target: 'target:9' } : cell) }
    })
    const shown = review.rows.flatMap(row => row.targets.filter(target => review.extraction.sheet.cells[target.cell].target === 1).map(target => target.existing))
    expect(shown).toEqual([null, 'cell:4'])
    const sheet = assembledSheet(review, workspace), everyone = sheet.targets.filter(target => target.label === '전체')
    expect(everyone.map(target => [target.key, target.id, target.applicationCondition])).toEqual([['target:2', 2, '']])
    expect(sheet.cells.filter(cell => cell.target === 'target:2').map(cell => cell.id === null ? null : cell.key)).toEqual(shown)
  })

  it('워커가 더한 전체는 다른 PDF 대상과 같은 지금 전체와 짝짓지 않아 신청 조건이 다른 두 대상이 합쳐지지 않는다', () => {
    const extraction = structuredClone(fixtures.hansville.extraction) as typeof fixtures.hansville.extraction & { data: { supplySheet: { targets: unknown[]; cells: unknown[] } } }
    extraction.data.supplySheet.targets.push({ key: 't1', label: '전체', applicationCondition: null }, { key: 't2', label: '전체', applicationCondition: '무주택세대구성원' })
    extraction.data.supplySheet.cells.push({ housingType: 'h0', target: 't1' }, { housingType: 'h1', target: 't1' }, { housingType: 'h0', target: 't2' })
    const { review, workspace } = scenario('hansville', extraction, extracted => {
      const sheet = hansvilleLinked(extracted), kept = sheet.targets.filter(target => target.applicationCondition !== '').map(target => target.key).concat('target:1')
      return { ...sheet, targets: sheet.targets.filter(target => kept.includes(target.key)), cells: sheet.cells.filter(cell => kept.includes(cell.target)), quotas: [], leaseTerms: [] }
    })
    expect(workspace.supply.sheet.targets.map(target => [target.label, target.applicationCondition])).toEqual([['일반', ''], ['전체', '무주택세대구성원']])
    expect(assembledSheet(review, workspace).targets.map(target => [target.id, target.label, target.applicationCondition]))
      .toEqual([[1, '일반', ''], [null, '전체', ''], [3, '전체', '무주택세대구성원']])
  })

  it.each([[[] as string[], 1], [['무주택 2순위'], null]])('이름이 같은 대상이 하나씩이면 신청 조건 문구가 달라도 짝지어 관리자가 고친 수를 묻고, 이름이 같은 대상이 더 있으면(%j) 짝짓지 않는다', (more, id) => {
    const { review, workspace } = scenario('hansville', undefined, extracted => {
      const sheet = hansvilleLinked(extracted)
      return { ...sheet, quotas: sheet.quotas.map(quota => ({ ...quota, count: quota.count + 5, adminModified: true })),
        targets: [{ ...sheet.targets[0], applicationCondition: '무주택 1순위' }, ...more.map((applicationCondition, at) => ({ ...sheet.targets[0], key: `target:${at + 9}`, id: at + 9, applicationCondition }))] }
    })
    const kept = workspace.supply.sheet.quotas.map(quota => quota.count)
    expect(review.rows.map(row => row.targets[0].existing)).toEqual(id ? ['cell:1', 'cell:2'] : [null, null])
    const sheet = assembledSheet(review, workspace)
    expect(sheet.targets.map(target => target.id)).toEqual([id])
    if (id) expect(sheet.quotas.map(quota => quota.count)).toEqual(kept)
  })

  it('공급표가 아직 없는 공고에서도 워커가 둔 전체 대상은 신청 조건이 있거나 함께 묶인 대상 이름이 미확인이어도 이름 없음이 아닌 전체로 보이고 저장된다', () => {
    const empty = () => ({ housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] })
    const withEveryone = (everyone: { applicationCondition: string | null }, unresolved: { path: string; reason: string }[] = []) => {
      const extraction = structuredClone(fixtures.hansville.extraction) as typeof fixtures.hansville.extraction & { data: { supplySheet: { targets: unknown[]; cells: unknown[] } } }
      extraction.data.supplySheet.targets.push({ key: 't1', label: '전체', ...everyone })
      extraction.data.supplySheet.cells.push({ housingType: 'h0', target: 't1' }, { housingType: 'h1', target: 't1' })
      const sheet = extraction.data.supplySheet as { unresolvedFields?: unknown[] }
      sheet.unresolvedFields = [...sheet.unresolvedFields ?? [], ...unresolved]
      // 이 응답의 '일반'은 이름 근거가 없어 확인이 필요하다. 이 시험과 상관없게 이름을 골라 두고 단지도 정한다.
      const { review: read, workspace, housing } = scenario('hansville', extraction, empty)
      const review = choose(read, '익산한스빌', 3055, housing[3055])
      review.labels[0].cells = review.labels[0].cells.map(cell => cell.field === 'label' ? editCell(cell, '일반') : cell)
      return { review, workspace }
    }
    // 다른 행의 대상 이름 미확인이 같은 '전체' 대상 하나로 모인 경우와, 대상 열 없는 행의 신청 조건이 남은 경우다.
    for (const { review, workspace } of [withEveryone({ applicationCondition: null }, [{ path: 'targets[1].label', reason: '대상 이름을 읽지 못했습니다.' }]),
      withEveryone({ applicationCondition: '무주택세대구성원' })]) {
      const everyone = review.rows.flatMap(row => row.targets.filter(target => review.extraction.sheet.cells[target.cell].target === 1))
      expect(everyone.map(target => targetName(review, target.cell))).toEqual(['전체', '전체'])
      expect(assembledSheet(review, workspace).targets.map(target => target.label)).toEqual(['일반', '전체'])
    }
  })

  it('공급대상 이름을 읽지 못하면 그 대상을 쓰는 첫 칸으로 보내 저장을 막고, 이름을 넣으면 풀린다', () => {
    const extraction = structuredClone(fixtures.hansville.extraction)
    extraction.data.supplySheet.targets[0].label = ''
    const { review, workspace } = scenario('hansville', extraction, hansvilleLinked)
    expect(() => assembleReview(review, workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'target:0:0', message: expect.stringContaining('공급대상 이름을 입력하세요') }))
    review.labels[0].cells = review.labels[0].cells.map(cell => cell.field === 'label' ? editCell(cell, '일반') : cell)
    expect(assembleReview(review, workspace, evidence).correction.sheet.targets.map(target => target.label)).toEqual(['일반'])
  })

  it('단지가 번갈아 나오는 공고에서 공급대상 이름이 비면, 저장은 화면이 이름을 묻는 칸(단지 순서로 처음 쓰는 칸)으로 보낸다', () => {
    // 주택형 0·2는 A단지, 1은 B단지다. 화면은 단지별로 묶어 0 → 2 → 1 순서로 보인다. 이름을 읽지 못한 대상은 주택형 1·2만 쓴다.
    const response = sheetResponse('A단지', [{ name: '26A', area: 26, count: 10 }, { name: '36A', area: 36, count: 11 }, { name: '46A', area: 46, count: 12 }]), sheet = response.data.supplySheet
    sheet.housingTypes[1].complexName = 'B단지'
    sheet.targets.push({ key: 't1', label: '', applicationCondition: null })
    sheet.cells = [{ housingType: 'h0', target: 't0' }, { housingType: 'h1', target: 't1' }, { housingType: 'h2', target: 't1' }]
    sheet.quotas = sheet.quotas.map((quota, at) => ({ ...quota, members: [sheet.cells[at]] }))
    sheet.leaseTerms = sheet.leaseTerms.map((lease, at) => ({ ...lease, members: [sheet.cells[at]] }))
    const extraction = extractionOf(response), workspace = workspaceOf(savedSheet(extraction, { id: 7, name: 'A단지' }))
    const review = createReview(extraction, workspace, { 7: [] })
    const asked = pendingItems(review).map(item => item.id).filter(id => id.startsWith('target:'))
    expect(asked).toEqual(['target:2:0'])
    expect(() => assembledSheet(review, workspace)).toThrow(expect.objectContaining({ reviewId: asked[0], message: expect.stringContaining('공급대상 이름을 입력하세요') }))
  })

  // 공고 공급표를 아직 만들지 않은 공고(지금 공급표가 빈 공고)에 처음 PDF를 반영하는 경우다.
  const emptySheet = () => ({ housingTypes: [], targets: [], cells: [], quotas: [], leaseTerms: [] })
  const gongjuFirst = (extraction: unknown = fixtures.gongju.extraction) => {
    const read = scenario('gongju', extraction, emptySheet)
    return { ...read, review: choose(read.review, '공주옥룡1', 2467, read.housing[2467]) }
  }

  it('추출이 읽은 공급대상 이름(가군·나군)은 그 대상을 쓰는 칸의 근거로 고른 채 두어 빈 공급표에도 바로 저장하고, 어느 칸에도 근거가 없는 이름만 확인 필요로 남긴다', () => {
    const { review, workspace } = gongjuFirst()
    expect(review.labels.map(entry => cellOf(entry.cells, 'label')).map(cell => [cell.state, cell.selected, cell.evidence?.path])).toEqual([['new', true, 'cells[0]'], ['new', true, 'cells[1]']])
    expect(pendingItems(review).map(item => item.id).filter(id => id.startsWith('target:'))).toEqual([])
    expect(assembleReview(review, workspace, evidence).correction.sheet.targets.map(target => target.label)).toEqual(['가군 (생계·의료급여수급자 등)', '나군 (일반 등)'])

    const bare = structuredClone(fixtures.gongju.extraction)
    bare.data.supplySheet.evidence = bare.data.supplySheet.evidence.filter(item => !item.path.startsWith('cells['))
    const unproven = gongjuFirst(bare)
    expect(unproven.review.labels.map(entry => cellOf(entry.cells, 'label')).map(cell => [cell.state, cell.selected])).toEqual([['confirm', false], ['confirm', false]])
    expect(pendingItems(unproven.review).map(item => item.id)).toContain('target:0:0')
    expect(() => assembleReview(unproven.review, unproven.workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'target:0:0', message: expect.stringContaining('공급대상 이름을 입력하세요') }))

    // 칸에서는 근거만 빌린다. 그 칸에 달린 미확인은 이름 칸의 것이 아니다.
    const noted = structuredClone(fixtures.gongju.extraction)
    noted.data.supplySheet.unresolvedFields.push({ path: 'cells[0]', reason: '칸 값을 확정하지 못함' })
    expect(cellOf(gongjuFirst(noted).review.labels[0].cells, 'label')).toMatchObject({ state: 'new', selected: true, note: '' })
  })

  it('지금 공급표 대상의 이름을 바꾸는 PDF 이름은 칸 근거가 있어도 확인 필요로 두고 기본은 지금 이름을 지킨다', () => {
    const { review, workspace } = scenario('gongju', undefined, extracted => {
      const sheet = gongjuLinked(extracted)
      sheet.targets[0] = { ...sheet.targets[0], label: '가군(생계·의료급여수급자 등)' }
      return sheet
    })
    expect(cellOf(review.labels[0].cells, 'label')).toMatchObject({ state: 'confirm', selected: false, before: '가군(생계·의료급여수급자 등)', value: '가군 (생계·의료급여수급자 등)' })
    expect(assembledSheet(review, workspace).targets.map(target => [target.key, target.label])).toEqual([['target:1', '가군(생계·의료급여수급자 등)'], ['target:2', '나군 (일반 등)']])
  })

  it('면적만 적힌 주택형 표기(26.37)는 숨기지 않고 확인 필요로 두어, PDF 추출값을 고르면 그 표기로 저장한다', () => {
    const extraction = structuredClone(fixtures.gongju.extraction)
    extraction.data.supplySheet.housingTypes[0].name = '26.37'
    const { review, workspace } = gongjuFirst(extraction)
    const name = cellOf(review.rows[0].cells, 'name')
    expect(name).toMatchObject({ state: 'confirm', selected: false, value: '26.37' })
    expect(name.note).toContain('면적만 적힌 표기')
    expect(pendingItems(review).map(item => item.id)).toContain('cell:housingTypes[0].name')
    expect(() => assembleReview(review, workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'cell:housingTypes[0].name', message: expect.stringContaining('주택형 표기를 확인하세요') }))
    review.rows[0].cells = review.rows[0].cells.map(cell => cell.field === 'name' ? chooseCellValue(cell, 'extracted') : cell)
    expect(cellOf(review.rows[0].cells, 'name')).toMatchObject({ selected: true, mode: 'extracted' })
    expect(pendingItems(review).map(item => item.id)).not.toContain('cell:housingTypes[0].name')
    expect(assembleReview(review, workspace, evidence).correction.sheet.housingTypes[0].name).toBe('26.37')
  })

  it('면적만 적힌 표기는 전용면적이 같은 단지 주택타입이 하나뿐이면 그것에 잇고, 이름이 있는 표기는 면적이 같아도 잇지 않고 새로 만든다', () => {
    const only = { id: 8575, name: '26', exclusiveArea: 26.37, supplyArea: 39.84, householdCount: null }
    const first = (name: string, candidates: typeof only[]) => {
      const extraction = structuredClone(fixtures.gongju.extraction)
      extraction.data.supplySheet.housingTypes[0].name = name
      const read = scenario('gongju', extraction, emptySheet)
      const review = choose(read.review, '공주옥룡1', 2467, candidates)
      review.rows[0].cells = review.rows[0].cells.map(cell => cell.field === 'name' && !cell.selected ? chooseCellValue(cell, 'extracted') : cell)
      const input = assembleReview(review, read.workspace, evidence), [type] = input.correction.sheet.housingTypes
      // 이은 주택타입의 이름은 면적만 적힌 표기로 바꾸지 않는다.
      expect(input.housingTypeValues?.map(value => value.name)).toEqual([null])
      return [type.name, type.housingTypeId, type.newHousingType?.name ?? null]
    }
    expect(first('26.37', [only])).toEqual(['26.37', 8575, null])
    // 같은 면적 주택타입이 둘이면 어느 것인지 알 수 없어 잇지 않는다.
    expect(first('26.37', [only, { ...only, id: 8576, supplyArea: 39.87 }])).toEqual(['26.37', null, '26.37'])
    expect(first('26.37', [{ ...only, exclusiveArea: 26.4 }])).toEqual(['26.37', null, '26.37'])
    // 단지 주택타입은 공고문 표기 이름으로 나눈다. 이름이 있는 표기는 면적이 같은 주택타입이 하나여도 그 이름으로 새로 만든다.
    expect(first('26A', [{ ...only, name: '26B' }])).toEqual(['26A', null, '26A'])

    // 같은 PDF 단지에 그 면적의 다른 주택형(26A)이 있으면 면적만 적힌 표기가 어느 집인지 알 수 없어 잇지 않는다.
    const both = structuredClone(fixtures.gongju.extraction), sheet = both.data.supplySheet
    sheet.housingTypes[0].name = '26.37'
    sheet.housingTypes.push({ ...sheet.housingTypes[0], key: 'h1', name: '26A' })
    sheet.cells.push({ housingType: 'h1', target: 't0' })
    const read = scenario('gongju', both, emptySheet)
    const review = choose(read.review, '공주옥룡1', 2467, [{ ...only, name: '26A' }])
    // 더한 26A는 자기 근거가 없어 표기도 확인 필요다. 두 주택형 모두 PDF 표기를 고른다.
    for (const row of review.rows) row.cells = row.cells.map(cell => cell.field === 'name' && !cell.selected ? chooseCellValue(cell, 'extracted') : cell)
    expect(assembleReview(review, read.workspace, evidence).correction.sheet.housingTypes.map(type => [type.name, type.housingTypeId, type.newHousingType?.name ?? null]))
      .toEqual([['26.37', null, '26.37'], ['26A', 8575, null]])
  })

  it('면적만 적힌 표기는 같은 PDF 단지의 다른 주택형이 그 주택타입 이름을 쓰면 잇지 않고, 같은 면적 주택타입이 둘이면 다른 행이 한 이름을 써도 나머지에 잇지 않는다', () => {
    const only = { id: 8575, name: '26', exclusiveArea: 26.37, supplyArea: 39.84, householdCount: null }
    const saved = (candidates: typeof only[], otherName: string, otherArea: number) => {
      const extraction = structuredClone(fixtures.gongju.extraction), sheet = extraction.data.supplySheet
      sheet.housingTypes[0].name = '26.37'
      sheet.housingTypes.push({ ...sheet.housingTypes[0], key: 'h1', name: otherName, exclusiveArea: otherArea })
      sheet.cells.push({ housingType: 'h1', target: 't0' })
      const read = scenario('gongju', extraction, emptySheet)
      const review = choose(read.review, '공주옥룡1', 2467, candidates)
      for (const row of review.rows) row.cells = row.cells.map(cell => cell.field === 'name' && !cell.selected ? chooseCellValue(cell, 'extracted') : cell)
      return assembleReview(review, read.workspace, evidence).correction.sheet.housingTypes.map(type => [type.name, type.housingTypeId, type.newHousingType?.name ?? null])
    }
    // 다른 행(면적 다름)이 이 주택타입 이름 '26'을 표기로 쓰면 면적 표기는 그 주택타입에 잇지 않고 새로 만든다.
    expect(saved([only], '26', 30)).toEqual([['26.37', null, '26.37'], ['26', 8575, null]])
    // 같은 면적 주택타입이 둘이면 한쪽 이름을 다른 행이 써도 남은 하나(27)에 잇지 않는다.
    expect(saved([only, { ...only, id: 8576, name: '27' }], '26', 30)).toEqual([['26.37', null, '26.37'], ['26', 8575, null]])
  })

  it('공고문에서 찾지 못한 전환보증금은 읽기 실패가 아니라 비워 둬도 되는 값으로 알리고, 비운 채 저장한다', () => {
    const { review, workspace } = gongjuFirst()
    const converted = cellOf(review.rows[0].targets[0].cells, 'convertedDeposit')
    expect(converted).toMatchObject({ state: 'unresolved', selected: false, value: null })
    expect(converted.note).toContain('공고문에 없는 항목이면 비워 두면 됩니다')
    expect(extractedBlockReason(converted)).toBe('')
    expect(pendingItems(review).map(item => item.id).filter(id => id.startsWith('target:'))).toEqual([])
    // 추출이 읽다가 확정하지 못했다고 알린 값은 그 까닭과 읽지 못했다는 안내를 그대로 보인다.
    const supplyArea = cellOf(review.rows[0].cells, 'supplyArea')
    expect(supplyArea.note).toContain('단일 공급면적을 확정할 수 없음')
    expect(extractedBlockReason(supplyArea)).toBe('PDF에서 값을 읽지 못했습니다.')
    expect(assembleReview(review, workspace, evidence).correction.sheet.leaseTerms.map(lease => [lease.rentalDeposit, lease.convertedDeposit])).toEqual([['2520000', null], ['3420000', null]])

    // 비워 둬도 된다는 안내는 전환보증금·입주 예정월에만 붙인다. 그 밖의 빈 값은 미확인 사유가 없어도 읽지 못했다고 알린다.
    const silent = structuredClone(fixtures.gongju.extraction)
    silent.data.supplySheet.unresolvedFields = []
    const bare = gongjuFirst(silent).review.rows[0].cells
    expect(cellOf(bare, 'expectedMoveInMonth').note).toContain('공고문에 없는 항목이면 비워 두면 됩니다')
    expect(cellOf(bare, 'supplyArea').note).not.toContain('비워 두면 됩니다')
    expect(extractedBlockReason(cellOf(bare, 'supplyArea'))).toBe('PDF에서 값을 읽지 못했습니다.')
    // 지금 전환보증금이 있으면 저장할 때 그 값을 지키므로 비워 둔다고 알리지 않는다.
    const kept = scenario('gongju', undefined, extracted => {
      const sheet = gongjuLinked(extracted)
      sheet.leaseTerms[0] = { ...sheet.leaseTerms[0], convertedDeposit: '1000000' }
      return sheet
    })
    const current = cellOf(kept.review.rows[0].targets[0].cells, 'convertedDeposit')
    expect(current).toMatchObject({ before: '1000000', value: null, state: 'unresolved' })
    expect(current.note).not.toContain('비워 두면 됩니다')
    expect(extractedBlockReason(current)).toBe('PDF에서 값을 읽지 못했습니다.')
    expect(assembledSheet(kept.review, kept.workspace).leaseTerms[0].convertedDeposit).toBe('1000000')
  })

  it('검토를 다시 만들 때 관리자가 고른 칸만 그 선택을 이어받고, 손대지 않은 칸은 지금 규칙의 기본값을 쓴다', () => {
    const { review, workspace, housing } = gongjuFirst()
    // 이전 규칙으로 저장한 초안: 공급대상 이름이 고르지 않은 확인 필요였다. 가군은 손대지 않았고 나군은 관리자가 비워 두기를 골랐다.
    const stale = structuredClone(review)
    const old = (reviewed: boolean) => (cell: Review['labels'][number]['cells'][number]) => cell.field === 'label'
      ? { ...cell, state: 'confirm' as const, selected: false, mode: 'keep' as const, reviewed, extracted: { ...cell.extracted, state: 'confirm' as const } } : cell
    stale.labels[0].cells = stale.labels[0].cells.map(old(false))
    stale.labels[1].cells = stale.labels[1].cells.map(old(true))
    const rebased = rebaseReview(stale, workspace, housing)
    expect(rebased.labels.map(entry => cellOf(entry.cells, 'label')).map(cell => [cell.mode, cell.selected, cell.reviewed])).toEqual([['extracted', true, false], ['keep', false, true]])
  })

  it('PDF에 없는 지금 주택형은 저장하면 지우는 것으로 반영 목록에 보이고, 요청은 PDF 주택형만 담은 공급표 하나다', () => {
    const { review, workspace } = daegu()
    expect(removedHousingTypes(review, workspace).map(type => type.key)).toEqual(['row:747', 'row:748'])
    expect(pendingChanges(review, workspace).filter(change => change.cell.label === '주택형 삭제').map(change => change.scope)).toEqual(['대구테크노폴리스4 · 공공임대', '다른 단지 · 39'])
    // 공고 단지가 단지 41에 연결돼 있어 단지를 정하지 않아도 저장된다.
    expect(pendingItems(review).filter(item => item.id.startsWith('row:'))).toEqual([])
    const request = assembleReview(review, workspace, evidence)
    expect(Object.keys(request.correction).sort()).toEqual(['operationId', 'reason', 'sheet', 'snapshotToken', 'sourcePage', 'sourceUrl'])
    expect(request.correction).toMatchObject({ snapshotToken: 'supply', reason: evidence.reason, sourcePage: '4' })
    const { sheet } = request.correction
    expect(sheet.housingTypes.map(type => [type.key, type.id, type.name, type.announcementComplexId, type.housingComplexId])).toEqual([
      ['new:t0', null, '051.9800A', 7, 41], ['new:t1', null, '059.9100A', 7, 41], ['new:t2', null, '059.9300B', 7, 41]])
    expect(sheet.quotas).toEqual([{ kind: 'WINNER', count: 200, members: ['new:c0'] }, { kind: 'WINNER', count: 25, members: ['new:c1'] }, { kind: 'WINNER', count: 15, members: ['new:c2'] }])
    expect(sheet.leaseTerms.map(lease => [lease.rentalDeposit, lease.members])).toEqual([['30000000', ['new:c0']], ['30000000', ['new:c1']], ['30000000', ['new:c2']]])
    expect(sheet.cells.map(cell => [cell.housingType, cell.target])).toEqual([['new:t0', 'target:1'], ['new:t1', 'target:1'], ['new:t2', 'target:1']])
    expect(request.housingTypeValues!.every(value => sheet.housingTypes.some(type => type.key === value.rowKey))).toBe(true)
  })

  it('공고문 PDF가 둘인 공고는 이 PDF에 없는 단지의 주택형을 기본으로 그대로 두고, 지우기로 고르면 지운다', () => {
    const { review, workspace } = daegu()
    const pdf = (attachmentId: number, fileName: string, fileType = 'ANNOUNCEMENT') => ({ attachmentId, fileName, fileType, fileUrl: `https://example.com/${attachmentId}` })
    workspace.detail.attachments = [pdf(1, '대구 공고문.pdf'), pdf(2, '다른 단지 공고문.pdf'), pdf(3, '신청서.pdf', 'REFERENCE')]
    // 지금 공급표의 다른 단지 39에 칸·모집 묶음·임대조건을 두어 그대로 옮기는지 본다.
    const current = workspace.supply.sheet, other = current.cells.find(cell => cell.housingType === 'row:748')!
    current.leaseTerms.push({ key: 'lease:748', id: 9, rentalDeposit: '12000000', monthlyRent: '150000', convertedDeposit: null, members: [other.key], adminModified: true })
    expect([current.quotas.some(quota => quota.members.includes(other.key)), current.leaseTerms.some(lease => lease.members.includes(other.key))]).toEqual([true, true])

    expect(removedHousingTypes(review, workspace).map(type => type.key)).toEqual(['row:747'])
    const { sheet } = assembleReview(review, workspace, evidence).correction
    expect(sheet.housingTypes.map(type => [type.key, type.id, type.name, type.displayOrder])).toEqual([
      ['new:t0', null, '051.9800A', 0], ['new:t1', null, '059.9100A', 1], ['new:t2', null, '059.9300B', 2], ['row:748', 748, '39', 3]])
    const kept = sheet.cells.filter(cell => cell.housingType === 'row:748')
    expect(kept.map(cell => [cell.key, cell.target])).toEqual([[other.key, other.target]])
    expect(sheet.targets.filter(target => target.key === other.target)).toHaveLength(1)
    expect(sheet.quotas.filter(quota => quota.members.includes(other.key))).toEqual(current.quotas.filter(quota => quota.members.includes(other.key)).map(({ kind, count, members }) => ({ kind, count, members })))
    expect(sheet.leaseTerms.filter(lease => lease.members.includes(other.key)).map(lease => lease.rentalDeposit))
      .toEqual(current.leaseTerms.filter(lease => lease.members.includes(other.key)).map(lease => lease.rentalDeposit))

    const removing = { ...review, removeComplexes: { 'n:다른 단지': true } }
    expect(removedHousingTypes(removing, workspace).map(type => type.key)).toEqual(['row:747', 'row:748'])
    expect(assembledSheet(removing, workspace).housingTypes.map(type => type.key)).toEqual(['new:t0', 'new:t1', 'new:t2'])
  })

  it('PDF 주택형에 단지 이름이 없어도 단지 정하기에서 단지를 고르면, 이 PDF에 없는 단지는 그대로 둘 수 있다', () => {
    const { review: named, workspace } = daegu()
    workspace.detail.attachments = [{ attachmentId: 1, fileName: 'a.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: 'b.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }]
    const [first] = named.extraction.sheet.housingTypes, decided = named.complexes[complexKey(first.complexName)]
    const unnamed = (housingComplexId: number | null) => ({ ...named,
      extraction: { ...named.extraction, sheet: { ...named.extraction.sheet, housingTypes: named.extraction.sheet.housingTypes.map((type, index) => index === 0 ? { ...type, complexName: '' } : type) } },
      complexes: { ...named.complexes, '': { ...decided, housingComplexId, announcementComplexId: null } } })
    // 단지를 정하기 전에는 어느 단지인지 몰라 모든 단지를 이 PDF 단지로 본다(단지 정하기 때문에 저장도 막힌다).
    expect(otherComplexes(unnamed(null), workspace)).toEqual([])
    const chosen = unnamed(decided.housingComplexId)
    expect(otherComplexes(chosen, workspace).map(group => [group.name, group.remove])).toEqual([['다른 단지', false]])
    expect(removedHousingTypes(chosen, workspace).map(type => type.key)).toEqual(['row:747'])
    expect(assembledSheet(chosen, workspace).housingTypes.map(type => type.key)).toContain('row:748')
  })

  it('공급표에 단지 열이 없는 단일 단지 공고문은 단지 이름 대신 저장할 단지 이름을 보이고, 정하지 못했으면 이름 없음으로 보인다', () => {
    const { review } = daegu()
    const unnamed = (complexName: string): Review => ({ ...review, rows: review.rows.map(row => ({ ...row, existing: null })),
      extraction: { ...review.extraction, sheet: { ...review.extraction.sheet, housingTypes: review.extraction.sheet.housingTypes.map(type => ({ ...type, complexName: '' })) } },
      complexes: { '': { announcementComplexId: 1, complexName, housingComplexId: 2, housingComplexName: null, supplyPnu: null, category: null } } })
    expect(complexGroups(unnamed('구리갈매역세권 A-1BL 신혼희망타운')).map(group => [group.key, group.name])).toEqual([['', '구리갈매역세권 A-1BL 신혼희망타운']])
    expect(complexGroups(unnamed('')).map(group => group.name)).toEqual(['단지 이름 없음'])
    // 이름 없이 단지만 정했으면 저장할 때처럼 연결한 단지 이름을 보인다.
    const linked = unnamed('')
    linked.complexes[''] = { ...linked.complexes[''], housingComplexName: '양산사송 LH 1단지' }
    expect(complexGroups(linked).map(group => group.name)).toEqual(['양산사송 LH 1단지'])
    expect(assembledSheet(linked, daegu().workspace).housingTypes.filter(type => type.housingComplexId === 2).map(type => type.complexName))
      .toEqual(linked.extraction.sheet.housingTypes.map(() => '양산사송 LH 1단지'))
  })

  it('그대로 둘 단지의 수가 이 PDF 단지 칸과 함께 묶여 있으면 원래 합계를 남은 칸에 저장하지 않고 단지 안내로 보낸다', () => {
    const { review, workspace } = daegu()
    workspace.detail.attachments = [{ attachmentId: 1, fileName: 'a.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: 'b.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }]
    const current = workspace.supply.sheet
    const mine = current.cells.find(cell => cell.housingType === 'row:747')!, other = current.cells.find(cell => cell.housingType === 'row:748')!
    current.quotas = [...current.quotas.filter(quota => !quota.members.includes(mine.key) && !quota.members.includes(other.key)),
      { key: 'quota:both', id: 31, kind: 'WINNER', count: 40, members: [mine.key, other.key], adminModified: false }]
    let error: unknown
    try { assembledSheet(review, workspace) } catch (cause) { error = cause }
    expect(error).toBeInstanceOf(ReviewError)
    expect(error).toMatchObject({ reviewId: 'notices', message: expect.stringContaining('다른 단지의 수가 다른 단지와 함께 묶여') })
    // 그 단지도 지우기로 고르면 묶음째 빠지므로 저장할 수 있다.
    expect(assembledSheet({ ...review, removeComplexes: { 'n:다른 단지': true } }, workspace).quotas.some(quota => quota.count === 40)).toBe(false)
  })

  it('PDF가 공급대상 표기를 바꿔도 그대로 둘 단지의 칸은 지금 표기의 대상에 남겨 서버가 같은 칸으로 짝짓게 한다', () => {
    const { review, workspace } = daegu()
    workspace.detail.attachments = [{ attachmentId: 1, fileName: 'a.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: 'b.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }]
    const current = workspace.supply.sheet, other = current.cells.find(cell => cell.housingType === 'row:748')!
    const saved = current.targets.find(target => target.key === other.target)!
    // 띄어쓰기만 다른 표기라 화면은 PDF 대상과 같은 대상으로 보지만, 서버는 표기 그대로 짝짓는다.
    const spaced = [...saved.label].join(' ')
    current.targets = current.targets.map(target => target.key === saved.key ? { ...target, label: spaced } : target)
    const sheet = assembledSheet(review, workspace)
    const keptCell = sheet.cells.find(cell => cell.housingType === 'row:748')!, keptTarget = sheet.targets.find(target => target.key === keptCell.target)!
    expect(keptTarget).toEqual(current.targets.find(target => target.key === saved.key))
    // 표기가 다른 PDF 대상은 지금 대상의 키를 쓰지 않아, 서버가 짝지은 뒤에도 두 대상의 키가 겹치지 않는다.
    const pdfTargets = sheet.targets.filter(target => sheet.cells.some(cell => cell.housingType !== 'row:748' && cell.target === target.key))
    expect(pdfTargets.map(target => [target.key, target.id])).toEqual([[expect.stringMatching(/^new:/), null]])
  })

  it('이 PDF 단지는 공고 단지·연결 단지·단지 이름 중 하나만 같아도 이 PDF 단지로 보고, PDF에 없는 주택형을 지운다', () => {
    const { review, workspace } = daegu()
    workspace.detail.attachments = [{ attachmentId: 1, fileName: 'a.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }, { attachmentId: 2, fileName: 'b.pdf', fileType: 'ANNOUNCEMENT', fileUrl: '' }]
    // 이름이 다른 지금 주택형도 PDF 단지와 같은 단지(41)에 연결돼 있으면 다른 단지가 아니다.
    workspace.supply.sheet.housingTypes = workspace.supply.sheet.housingTypes.map(type => type.key === 'row:747' ? { ...type, complexName: '대구 테크노 4단지', announcementComplexId: null } : type)
    expect(removedHousingTypes(review, workspace).map(type => type.key)).toEqual(['row:747'])
  })

  it('공고문 단지명이 지금 단지명과 달라도 이름이 비슷하다고 잇지 않고, 단지 찾기가 주소로 정한 단지의 주택형과 짝짓는다', () => {
    // 공고문은 '첨단H-2BL', 지금 공급표는 '광주첨단H-2BL'(단지 960)이다.
    const unresolved = scenario('gwangju').review
    expect(unresolved.rows.map(row => row.existing?.key ?? null)).toEqual([null, null, null, null, null, null, null])
    expect(Object.values(unresolved.complexes).map(complex => complex.housingComplexId)).toEqual([null, null, null])
    const { review: linked, workspace } = scenario('gwangju', undefined, undefined, gwangjuLinked())
    expect(linked.rows.slice(1, 3).map(row => row.existing?.key)).toEqual(['row:23', 'row:24'])
    // 짝지은 지금 주택형이 있으면 그 주택형의 단지를 그대로 쓴다.
    expect(linked.complexes['첨단H-2BL']).toMatchObject({ housingComplexId: 960, complexName: '광주첨단H-2BL' })
    // H-1BL의 지금 주택형('아파트')은 이름이 공고문 주택형과 달라 짝이 없다. 단지 찾기가 정한 단지에 공고문 단지명으로 잇고, 지금 주택형은 저장하면 지운다.
    expect(linked.rows[0].existing).toBeNull()
    expect(linked.complexes['첨단H-1BL']).toMatchObject({ housingComplexId: 962, complexName: '첨단H-1BL', announcementComplexId: null, auto: true })
    expect(removedHousingTypes(linked, workspace).map(type => type.key)).toEqual(['row:22'])
  })

  it('단지 찾기가 공고문 주소로 찾은 단지와 지금 연결이 다르면 연결은 그대로 두고 알리며, 같거나 관리자가 고른 단지면 알리지 않는다', () => {
    const { review: agreed, workspace, housing } = scenario('gwangju', undefined, undefined, gwangjuLinked())
    expect(complexLinkWarnings(agreed)).toEqual([])
    // 지금 공급표의 첨단H-2BL 주택형은 단지 960에 연결돼 있는데(기관 API 정제에서 온 연결), 공고문 주소로는 다른 단지(970)를 찾았다.
    const current = structuredClone(workspace)
    current.supply.sheet.housingTypes.forEach(type => { if (type.housingComplexId === 960) type.complexName = '첨단H-2BL' })
    const resolutions = gwangjuLinked()
    resolutions.complexes[1] = { ...resolutions.complexes[1], housingComplexId: 970, housingComplexName: '주소로 찾은 단지' }
    const differs = createReview(agreed.extraction, current, housing, resolutions)
    expect(differs.rows.slice(1, 3).map(row => row.existing?.housingComplexId)).toEqual([960, 960])
    expect(complexLinkWarnings(differs)).toEqual(["첨단H-2BL: 공고문 주소로 찾은 단지는 '주소로 찾은 단지'인데 지금 연결은 '광주첨단H-2BL'입니다. 연결이 맞는지 확인하세요."])
    // 관리자가 이 화면에서 고른 단지는 그 결정을 따른다.
    const chosen = { ...agreed, complexes: { ...agreed.complexes, '첨단H-1BL': { ...agreed.complexes['첨단H-1BL'], housingComplexId: 980, housingComplexName: '고른 단지', chosen: true } } }
    expect(complexLinkWarnings(chosen)).toEqual([])
  })

  it('확인 필요는 공급정보(단지 → 주택형 값 → 대상별 칸) 다음 일정 순서이고, 단지 확인은 단지 정하기로 옮긴다', () => {
    // 공급대상 이름은 그 대상을 쓰는 칸의 근거로 고른다. 대상별 칸 확인이 남도록 칸 근거를 지운다.
    const extraction = structuredClone(fixtures.gwangju.extraction)
    extraction.data.supplySheet.evidence = extraction.data.supplySheet.evidence.filter(item => !item.path.startsWith('cells['))
    const { review } = scenario('gwangju', extraction), ids = pendingItems(review).map(item => item.id)
    expect(ids[0]).toBe('row:0')
    expect(ids.indexOf('cell:housingTypes[2].name')).toBeLessThan(ids.indexOf('target:2:4'))
    expect(ids.indexOf('target:2:4')).toBeLessThan(ids.indexOf('target:3:1'))
    expect(ids.at(-1)).toBe('schedule:3')
    expect(pendingJumpTarget('row:0', review)).toBe('complex:첨단H-1BL')
    expect(pendingJumpTarget('target:2:0', review)).toBe('target:2:0')
  })

  it('공급대상 이름·신청 조건 확인은 대상을 쓰는 칸마다가 아니라 대상 하나에 한 번, 화면 순서로 처음 쓰는 칸에서 묻는다', () => {
    const extraction = structuredClone(fixtures.gwangju.extraction)
    extraction.data.supplySheet.evidence = extraction.data.supplySheet.evidence.filter(item => !item.path.startsWith('cells['))
    const { review } = scenario('gwangju', extraction)
    const targetOf = (row: number, at: number) => review.extraction.sheet.cells[review.rows[row].targets[at].cell].target
    const asked = pendingItems(review).filter(item => item.id.startsWith('target:')).map(item => item.id)
    // 대상 1은 주택형 1·2·3·5·7에 쓰이지만 처음 쓰는 주택형 1에서만 묻는다.
    expect(targetOf(0, 1)).toBe(targetOf(2, 1))
    expect(asked).toContain('target:0:1')
    expect(asked).not.toContain('target:2:1')
    expect(new Set(asked.map(id => { const [, row, at] = id.split(':').map(Number); return targetOf(row, at) })).size).toBe(asked.length)
    // 처음 쓰는 칸에서 이름을 정하면 그 대상을 쓰는 다른 칸에도 확인이 남지 않는다.
    const label = review.labels[targetOf(0, 1)], answered = { ...review, labels: review.labels.map(entry => entry === label ? { ...entry, cells: entry.cells.map(cell => chooseCellValue(cell, 'extracted')) } : entry) }
    expect(pendingItems(answered).map(item => item.id).filter(id => id.startsWith('target:')).some(id => { const [, row, at] = id.split(':').map(Number); return targetOf(row, at) === targetOf(0, 1) })).toBe(false)
  })

  it('직접 입력 형식 오류는 저장하지 않고 기존 값 사용으로 되돌릴 수 있다', () => {
    const { review, workspace } = scenario('hansville', undefined, hansvilleLinked)
    const row = review.rows[0], index = row.cells.findIndex(cell => cell.field === 'exclusiveArea')
    row.cells[index] = editCell(row.cells[index], '숫자 아님')
    expect(() => assembleReview(review, workspace, evidence)).toThrow('직접 입력값을 확인')
    row.cells[index] = chooseCellValue(row.cells[index], 'keep')
    expect(assembleReview(review, workspace, evidence).correction.sheet.housingTypes[0].exclusiveArea).toBe(workspace.supply.sheet.housingTypes[0].exclusiveArea)
  })

  it('공급대상 분류는 짝지은 지금 대상의 분류를, 없으면 AI 워커가 읽은 분류를 저장하고, 화면에서 고친 분류만 최신 공급표 위에 이어받는다', () => {
    const extraction = structuredClone(fixtures.hansville.extraction), targets: unknown[] = extraction.data.supplySheet.targets
    // 이 화면이 모르는 이름(새 워커 상수)은 버린다.
    targets[0] = { key: 't0', label: '일반', applicationCondition: null, groups: ['GENERAL', 'NEW_WORKER_GROUP'] }
    const withGroups = (groups: TargetGroup[]) => (extracted: Extraction) => {
      const sheet = hansvilleLinked(extracted)
      return { ...sheet, targets: sheet.targets.map(target => ({ ...target, groups })) }
    }
    const fresh = scenario('hansville', extraction, withGroups([]))
    expect(fresh.review.labels.map(entry => entry.groups)).toEqual([['GENERAL']])
    expect(assembledSheet(fresh.review, fresh.workspace).targets.map(target => [target.key, target.groups])).toEqual([['target:1', ['GENERAL']]])

    // 관리자가 공급표 화면에서 고친 분류는 다시 PDF로 보정해도 유지한다.
    const { review, workspace, housing } = scenario('hansville', extraction, withGroups(['GENERAL', 'ELDERLY']))
    expect(review.labels[0].groups).toEqual(['GENERAL', 'ELDERLY'])
    const latest = workspaceOf(withGroups(['YOUTH'])(review.extraction), { events: workspace.events })
    expect(rebaseReview(review, latest, housing).labels[0].groups).toEqual(['YOUTH'])

    const edited: Review = { ...review, labels: [{ ...review.labels[0], groups: ['GENERAL', 'HOUSING_VULNERABLE'], groupsEdited: true }] }
    expect(assembledSheet(edited, workspace).targets[0].groups).toEqual(['GENERAL', 'HOUSING_VULNERABLE'])
    expect(rebaseReview(edited, latest, housing).labels[0]).toMatchObject({ groups: ['GENERAL', 'HOUSING_VULNERABLE'], groupsEdited: true })
  })

  it('초안의 연결을 바꾼 뒤 다른 관리자가 먼저 단지를 변경하면 새 연결과 그 주택타입을 유지한다', () => {
    const { review } = scenario('hansville', undefined, hansvilleLinked)
    const draft = choose(review, '익산한스빌', 700, [])
    expect(pendingChanges(draft).filter(change => change.cell.field === 'housingComplexId')).toHaveLength(1)
    const row = draft.rows[0]
    row.cells = row.cells.map(cell => cell.kind === 'housingType' ? editCell(cell, '820') : cell)
    row.priceTarget = 0
    const { workspace } = scenario('hansville', undefined, extraction => {
      const sheet = linked(701, '익산한스빌')(extraction)
      sheet.housingTypes[0].housingTypeId = 930
      return sheet
    })
    const restored = rebaseReview(draft, workspace, { 701: [] })
    expect(restored.rows[0].priceTarget).toBeUndefined()
    expect(assembledSheet(restored, workspace).housingTypes[0]).toMatchObject({ housingComplexId: 701, housingTypeId: 930 })
  })

  it('최신 공급표로 다시 비교해도 단지 정하기에서 고른 단지와 칸 선택을 이어받는다', () => {
    const { review, workspace, housing } = scenario('hansville')
    const chosen = choose(review, '익산한스빌', 3055, housing[3055])
    chosen.shared[0] = { ...chosen.shared[0], cell: editCell(chosen.shared[0].cell, '180') }
    const rebased = rebaseReview(chosen, workspace, housing)
    expect(rebased.complexes['익산한스빌']).toMatchObject({ housingComplexId: 3055, chosen: true })
    expect(rebased.shared[0].cell).toMatchObject({ value: 180, mode: 'manual' })
  })

  it('답하지 않은 일정 확인이 최신 공고에서 필요 없어지면 적용 안 함으로 남기지 않고 새 제안을 따른다', () => {
    const { review, workspace, housing } = scenario('gongju', undefined, gongjuLinked)
    const at = review.schedules.findIndex(schedule => schedule.include && !schedule.proposal.needsConfirmation)
    const asked = (reviewed: boolean) => ({ ...review, schedules: review.schedules.map((schedule, index) => index === at
      ? { ...schedule, include: false, reviewed, proposal: { existingIds: [], needsConfirmation: true, reason: '단지별 기간이 달라 합치지 않습니다.' } } : schedule) })
    expect(rebaseReview(asked(false), workspace, housing).schedules[at]).toMatchObject({ include: true, proposal: review.schedules[at].proposal })
    // 적용 안 함을 직접 골랐으면 그 결정을 지킨다.
    expect(rebaseReview(asked(true), workspace, housing).schedules[at].include).toBe(false)
  })
})

it('광주첨단의 단지별 일정은 기존 ID마다 복사하고 새 방문접수도 추가한다', () => {
  const { review, workspace } = scenario('gwangju', undefined, linked(961, '첨단H-3BL'))
  const request = assembleReview(review, workspace, evidence)
  const changed = request.schedules.filter(schedule => schedule.existingId !== null)
  expect(changed).toHaveLength(12)
  expect(new Set(changed.map(schedule => schedule.existingId)).size).toBe(12)
  expect(request.schedules.filter(schedule => schedule.existingId === null)).toHaveLength(1)
  expect(request.document.schedules).toHaveLength(13)
})

it('잘못된 금액·날짜·코드는 자동으로 보정하지 않는다', () => {
  expect(validCellValue('money', '999999999999999999')).toBe(true)
  expect(validCellValue('money', '4,076,000')).toBe(false)
  expect(validCellValue('date', '2026-02-30')).toBe(false)
  expect(validCellValue('datetime', '2026-10-22T25:00')).toBe(false)
  expect(validCellValue('scheduleType', 'MOVE_IN')).toBe(true)
  expect(validCellValue('scheduleType', 'DOCUMENT_RESULT')).toBe(false)
})

it('일정 대응을 새 일정으로 바꾸면 현재값도 다시 계산한다', () => {
  const { review, workspace } = scenario('gwangju')
  const next = remapSchedule(review, 0, [], workspace)
  expect(next.cells.every(cell => cell.before === null)).toBe(true)
  expect(next.proposal.existingIds).toEqual([])
})

it('기존 일정 연결이나 날짜 근거가 불명확한 일정은 기본 반영하지 않는다', () => {
  const { review, workspace, housing } = scenario('gwangju')
  const initial = createReview(review.extraction, workspace, housing)
  const uncertain = initial.schedules.filter(schedule => schedule.proposal.needsConfirmation)
  expect(uncertain.length).toBeGreaterThan(0)
  expect(uncertain.every(schedule => !schedule.include)).toBe(true)
})

it('기존 값·보정 값·직접 입력을 바꿔도 원래 추출값과 수동 초안을 유지한다', () => {
  const { review } = scenario('gongju')
  const original = cellOf(review.rows[0].cells, 'name')
  const edited = editCell(chooseCellValue(original, 'manual'), '26 관리자 수정')
  const kept = chooseCellValue(edited, 'keep')
  expect(kept.selected).toBe(false)
  const extracted = chooseCellValue(kept, 'extracted')
  expect(extracted).toMatchObject({ value: '26', selected: true, mode: 'extracted' })
  expect(extracted.extracted.value).toBe('26')
  expect(chooseCellValue(extracted, 'manual')).toMatchObject({ value: '26 관리자 수정', mode: 'manual' })
})

it('접수처가 없던 공고에 PDF가 접수처명 없이 연락처·방식만 주면 접수처명을 확인 필요로 잡고, 입력하거나 접수처 값을 고르지 않으면 풀린다', () => {
  const extraction = structuredClone(fixtures.gongju.extraction)
  extraction.data.receptionPlace.name = null as unknown as string
  extraction.evidence = extraction.evidence.filter(item => item.path !== 'receptionPlace.name')
  const { review, workspace } = scenario('gongju', extraction, gongjuLinked)
  review.schedules.forEach(schedule => { schedule.reviewed = true })
  // 예전 응답의 접수처 객체 하나는 첫 접수처로 읽는다. 이름을 못 읽은 새 접수처는 기본으로 빼 두고, 저장하기로 하면 이름을 요구한다.
  const [place] = review.reception
  expect(place).toMatchObject({ extracted: 0, existing: null, include: false })
  expect(place.cells.filter(cell => cell.selected).map(cell => cell.field)).toEqual(['method', 'contact'])
  expect(pendingItems(review).map(item => item.id)).not.toContain('cell:receptionPlaces[0].name')
  expect(assembleReview(review, workspace, evidence).fields).not.toContain('receptionPlaces')
  const included = { ...review, reception: [{ ...place, include: true }] }
  expect(pendingItems(included).map(item => item.id)).toContain('cell:receptionPlaces[0].name')
  expect(() => assembleReview(included, workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'cell:receptionPlaces[0].name', message: expect.stringContaining('접수처명이 필요합니다') }))
  const typed = { ...included, reception: [{ ...place, include: true, cells: place.cells.map(cell => cell.field === 'name' ? editCell(cell, 'LH 청약플러스') : cell) }] }
  expect(pendingItems(typed).map(item => item.id)).not.toContain('cell:receptionPlaces[0].name')
  const saved = assembleReview(typed, workspace, evidence)
  expect(saved.fields).toContain('receptionPlaces')
  expect(saved.document.receptionPlaces).toEqual([{ name: 'LH 청약플러스', method: 'VISIT', address: null, contact: '1600-1004', url: null, guidance: null }])
  expect(place.cells.find(cell => cell.field === 'name')!.before).toBeNull()
})

it('저장된 일시(초까지)와 PDF·입력값(분까지)이 같은 시각이면 바뀐 값으로 보지 않는다', () => {
  const extraction = structuredClone(fixtures.gongju.extraction)
  extraction.data.schedules[1] = { ...extraction.data.schedules[1], name: '당첨자 발표', startAt: '2027-02-26T00:00', endAt: '2027-02-26T00:00' }
  const { review } = scenario('gongju', extraction)
  const start = review.schedules[1].cells.find(cell => cell.field === 'startAt')!
  expect([start.before, start.value, start.state]).toEqual(['2027-02-26T00:00:00', '2027-02-26T00:00:00', 'same'])
  expect(editCell(start, '2027-02-26T00:00').state).toBe('same')
  expect(editCell(start, '2027-02-26T14:00')).toMatchObject({ value: '2027-02-26T14:00:00', state: 'changed' })
})

it('접수 시작일만 PDF 값으로 바꿔 기존 종료일보다 늦어지면 두 날짜를 확인 필요로 잡고 적용을 막는다', () => {
  const { review, workspace } = scenario('gongju', undefined, gongjuLinked)
  review.schedules.forEach(schedule => { schedule.reviewed = true })
  review.metadata = review.metadata.map(cell => cell.field === 'applicationEndDate' ? { ...cell, before: '2026-10-20', selected: false, mode: 'keep' as const } : cell)
  expect(pendingItems(review).map(item => item.id)).toEqual(expect.arrayContaining(['cell:announcement.applicationStartDate', 'cell:announcement.applicationEndDate']))
  expect(() => assembleReview(review, workspace, evidence)).toThrow(expect.objectContaining({ reviewId: 'cell:announcement.applicationStartDate', message: expect.stringContaining('접수 종료일(2026-10-20)이 시작일(2026-10-27)보다 빠릅니다') }))
  review.metadata = review.metadata.map(cell => cell.field === 'applicationEndDate' ? chooseCellValue(cell, 'extracted') : cell)
  expect(pendingItems(review).map(item => item.id)).not.toContain('cell:announcement.applicationEndDate')
})

it('URL은 서버와 같이 소문자 http(s)://로 시작하고 공백이 없어야 한다', () => {
  expect(validCellValue('url', 'https://apply.lh.or.kr')).toBe(true)
  expect(validCellValue('url', 'HTTPS://apply.lh.or.kr')).toBe(false)
  expect(validCellValue('url', 'https:apply.lh.or.kr')).toBe(false)
  expect(validCellValue('url', 'apply.lh.or.kr')).toBe(false)
})

it('서버가 칸 경로로 돌려준 기본정보·접수처 검증 메시지를 화면 칸 이름과 위치로 바꾼다', () => {
  const { review } = scenario('gongju')
  // 접수처 순번은 저장한 접수처의 순번이다. 뺀 접수처는 세지 않는다.
  const reception = [{ ...review.reception[0], include: false }, { ...review.reception[0], extracted: 1, include: true, cells: review.reception[0].cells.map(cell => ({ ...cell, path: cell.path.replace('[0]', '[1]') })) }]
  expect(serverFieldError({ ...review, reception }, 'receptionPlaces[0].name: 필수 값입니다.')).toEqual({ message: '접수처명: 필수 값입니다.', reviewId: 'cell:receptionPlaces[1].name' })
  expect(serverFieldError(review, 'applicationEndDate: 필수 값입니다. / receptionPlaces[0].name: 필수 값입니다.')).toEqual({ message: '접수 종료일: 필수 값입니다.', reviewId: 'cell:announcement.applicationEndDate' })
  expect(serverFieldError(review, 'originalUrl: HTTP(S) URL이어야 합니다.')).toBeNull()
  expect(serverFieldError(review, '적용할 변경이 없습니다. 현재값과 다른 항목을 선택하세요.')).toBeNull()
})

it('한글 문장에 섞인 한자는 확인 필요로 표시하고 기본 반영에서 뺀다', () => {
  expect(['生계·의료급여수급자 등', '일반 등', 'H-1BL 행복주택', '청년 소득無', null].map(foreignCharacters)).toEqual(['生', '', '', '', ''])
  const { review, workspace, housing } = scenario('gongju')
  const extraction = structuredClone(review.extraction)
  extraction.sheet.targets[0].label = '生계·의료급여수급자 등'
  const cell = createReview(extraction, workspace, housing).labels[0].cells.find(item => item.field === 'label')
  expect(cell).toMatchObject({ state: 'confirm', selected: false })
  expect(cell?.note).toContain('한자·외국 문자(生)')
})

it('일정 일시는 자정이면 날짜만, 시각이 있으면 시:분까지 보여 준다', () => {
  expect(['2026-06-01T00:00:00', '2026-06-01T16:00:00', '2026-06-01T09:30', '2026-06-01', null].map(shownDateTime))
    .toEqual(['2026-06-01', '2026-06-01 16:00', '2026-06-01 09:30', '2026-06-01', '미확인'])
})

it('정정공고는 PDF의 원공고 공고일로 기존 공고일을 덮지 않고, 일반 공고는 다른 공고일을 반영한다', () => {
  const { review, workspace, housing } = scenario('hansville')
  const posted = (name: string) => createReview(review.extraction, { ...workspace, detail: { ...workspace.detail, data: { ...workspace.detail.data, name, postedDate: '2026-10-10' } } }, housing)
    .metadata.find(cell => cell.field === 'postedDate')!
  expect(posted('[정정공고]익산한스빌 예비입주자 모집')).toMatchObject({ value: '2026-10-08', state: 'changed', selected: false, mode: 'keep' })
  expect(posted('[정정공고]익산한스빌 예비입주자 모집').note).toContain('원공고 공고일')
  expect(posted('익산한스빌 예비입주자 모집')).toMatchObject({ state: 'changed', selected: true, mode: 'extracted' })
  // 정정공고라도 PDF 공고일이 더 늦으면 원공고 날짜가 아니므로 반영한다.
  expect(createReview(review.extraction, { ...workspace, detail: { ...workspace.detail, data: { ...workspace.detail.data, name: '[정정공고]익산한스빌', postedDate: '2026-10-01' } } }, housing)
    .metadata.find(cell => cell.field === 'postedDate')).toMatchObject({ selected: true })
})

it('미확정 공고의 필수 일정·유형이 비면 확인 필요로 표시하고 서버 요청 전에 해당 입력을 안내하며, 개별 안내가 있어 당첨자 발표일은 비워도 된다', () => {
  const { review, workspace } = scenario('hansville', undefined, hansvilleLinked)
  workspace.detail.summary.announcement = { ...workspace.detail.summary.announcement!, releaseStatus: 'UNCONFIRMED' }
  workspace.detail.data.rentalType = null
  workspace.detail.data.recruitmentType = null
  review.metadata = review.metadata.map(cell => ['applicationStartDate', 'applicationEndDate', 'winnerAnnouncementDate'].includes(cell.field)
    ? { ...cell, before: null, selected: false } : cell)
  const release = { rentalType: '', recruitmentType: '' }
  expect(pendingItems(review, workspace, release).map(item => item.id)).toEqual(expect.arrayContaining([
    'cell:announcement.applicationStartDate', 'cell:announcement.applicationEndDate',
    'release:rentalType', 'release:recruitmentType',
  ]))
  expect(pendingItems(review, workspace, release).map(item => item.id)).not.toContain('cell:announcement.winnerAnnouncementDate')
  expect(() => assembleReview(review, workspace, evidence, release)).toThrow(/접수 시작일/)
})

describe('접수처 여러 곳', () => {
  const online = { name: 'LH청약플러스', method: 'ONLINE', address: null, contact: '1600-1004', url: 'https://apply.lh.or.kr', guidance: '모바일 앱으로도 신청할 수 있습니다' }
  const visitA = { name: '익산 견본주택', method: 'VISIT', address: '익산시 1', contact: '063-000-0001', url: null, guidance: '인터넷 취약계층만 현장 접수' }
  const visitB = { name: '전주 지사', method: 'VISIT', address: '전주시 2', contact: '063-000-0002', url: null, guidance: null }
  function withPlaces(stored: Record<string, unknown>[]) {
    const extraction = structuredClone(fixtures.gongju.extraction) as unknown as { data: Record<string, unknown>; evidence: { path: string; page: number; quote: string }[] }
    delete extraction.data.receptionPlace
    extraction.data.receptionPlaces = [online, visitA, visitB]
    // 공주 공고의 예전 접수처 안내(해당 없음·미확인)는 첫 접수처 경로로 읽히므로 이 시험에서는 걷어 낸다.
    const notes = extraction as unknown as { notApplicable: { path: string }[]; data: { unresolvedFields: { path: string }[] } }
    notes.notApplicable = notes.notApplicable.filter(item => !item.path.startsWith('receptionPlace'))
    notes.data.unresolvedFields = notes.data.unresolvedFields.filter(item => !item.path.startsWith('receptionPlace'))
    extraction.evidence = [...extraction.evidence.filter(item => !item.path.startsWith('receptionPlace')),
      ...[0, 1, 2].map(index => ({ path: `receptionPlaces[${index}]`, page: 1, quote: `접수처 ${index}` }))]
    const { review: base, workspace, housing } = scenario('gongju', extraction, gongjuLinked)
    workspace.detail.data.receptionPlaces = stored as never
    return { review: createReview(base.extraction, workspace, housing), workspace, housing }
  }

  it('PDF 접수처를 방식·이름이 같은 기존 접수처와 짝짓고, 지금 순서를 지키며 새 접수처는 뒤에 붙이고, 짝 없는 기존 접수처는 빼면 지운다', () => {
    const storedOnline = { ...online, contact: '1600-0000', guidance: null }, mail = { name: '우편 접수', method: 'MAIL', address: '사서함 1', contact: null, url: null, guidance: null }
    const { review, workspace } = withPlaces([mail, storedOnline])
    expect(review.reception.map(entry => [entry.extracted, entry.existing, entry.include])).toEqual([[null, 0, true], [0, 1, true], [1, null, true], [2, null, true]])
    const onlineCells = review.reception[1].cells
    expect(onlineCells.filter(cell => cell.selected).map(cell => cell.field)).toEqual(['contact', 'guidance'])
    const saved = assembleReview(review, workspace, evidence)
    expect(saved.fields).toContain('receptionPlaces')
    expect(saved.document.receptionPlaces).toEqual([mail, online, visitA, visitB])
    // 우편 접수처를 빼면 지운다. 바뀐 값 목록에 접수처 삭제로 보인다.
    const dropped = { ...review, reception: review.reception.map((entry, index) => index === 0 ? { ...entry, include: false } : entry) }
    expect(assembleReview(dropped, workspace, evidence).document.receptionPlaces).toEqual([online, visitA, visitB])
    expect(pendingChanges(dropped).filter(change => change.section === '접수처' && change.cell.label === '접수처 삭제')).toHaveLength(1)
  })

  it('방식이 같아도 주소가 다른 기존 접수처와는 짝짓지 않아 다른 접수처의 주소·연락처가 섞이지 않는다', () => {
    const lh = { name: 'LH 접수처', method: 'VISIT', address: '충주시 2', contact: '043-000-0000', url: null, guidance: null }
    const { review, workspace } = withPlaces([lh])
    expect(review.reception.map(entry => [entry.extracted, entry.existing])).toEqual([[null, 0], [0, null], [1, null], [2, null]])
    expect(assembleReview(review, workspace, evidence).document.receptionPlaces).toEqual([lh, online, visitA, visitB])
  })

  it('이름이 없는 LH 현장 접수처도 도로명·건물번호가 같은 PDF 접수처와 짝짓고, 예전 보정이 따로 더한 같은 곳은 중복으로 기본에서 뺀다', () => {
    const lh = { name: '관리사무소', method: 'VISIT', address: '익산시 목천로 30-14(한스빌) 관리사무소', contact: '063-000-0001', url: null, guidance: '* 자세한 사항은 공고문을 확인하시기 바랍니다.' }
    const pdfVisit = { ...visitA, address: '익산시 목천로 30-14' }
    const { review, workspace } = withPlaces([lh])
    const placed = createReview({ ...review.extraction, receptionPlaces: [online, pdfVisit] }, workspace, scenario('gongju').housing)
    expect(placed.reception.map(entry => [entry.extracted, entry.existing, entry.include])).toEqual([[1, 0, true], [0, null, true]])
    // 지금 주소가 더 자세하면(괄호 속 단지명) 기존 주소를 기본으로 둔다. 이름은 공고문 표기로 바꾼다.
    const visit = placed.reception[0].cells
    expect(visit.find(cell => cell.field === 'name')).toMatchObject({ value: '익산 견본주택', selected: true })
    // 기존 주소가 PDF 주소를 그대로 담고 있어 확인할 칸으로 묻지 않는다. PDF 주소를 고르면 그 값으로 바꾼다.
    const address = visit.find(cell => cell.field === 'address')!
    expect(address).toMatchObject({ selected: false, state: 'same', note: '현재값이 더 자세합니다.' })
    expect(chooseCellValue(address, 'extracted')).toMatchObject({ selected: true, state: 'changed', value: '익산시 목천로 30-14' })
    expect(assembleReview(placed, workspace, evidence).document.receptionPlaces).toHaveLength(2)

    // 예전 보정이 LH 접수처(안내문이 이름이 된 것) 곁에 같은 곳을 따로 더해 둔 공고는, PDF와 짝지은 접수처를 남기고 LH 쪽을 중복으로 뺀다.
    const stale = { ...lh, name: '* 자세한 사항은 반드시 공고문을 확인하시기 바랍니다.' }
    const doubled = withPlaces([stale, { ...pdfVisit, guidance: null }])
    const again = createReview({ ...doubled.review.extraction, receptionPlaces: [online, pdfVisit] }, doubled.workspace, doubled.housing)
    expect(again.reception.map(entry => [entry.extracted, entry.existing, entry.include, entry.duplicateOf ?? null])).toEqual([[null, 0, false, 1], [1, 1, true, null], [0, null, true, null]])
    expect(assembleReview(again, doubled.workspace, evidence).document.receptionPlaces).toEqual([pdfVisit, online])
    // PDF에 현장 접수처가 없어 둘 다 짝이 없으면 앞 접수처를 남기고 뒤 접수처만 중복으로 뺀다.
    const unpaired = createReview({ ...doubled.review.extraction, receptionPlaces: [online] }, doubled.workspace, doubled.housing)
    expect(unpaired.reception.filter(entry => entry.extracted === null).map(entry => [entry.existing, entry.include, entry.duplicateOf ?? null])).toEqual([[0, true, null], [1, false, 0]])
  })

  it('워커가 주소만 있는 현장 접수처를 인터넷 접수로 내도 현장 접수로 읽어 같은 곳인 기존 접수처와 짝짓는다', () => {
    const lh = { name: 'LH 현장 접수처', method: 'VISIT', address: '경기도 성남시 분당구 성남대로 54번길 3', contact: null, url: null, guidance: null }
    const { review, workspace, housing } = withPlaces([lh])
    const placed = createReview({ ...review.extraction, receptionPlaces: [{ ...visitB, method: 'ONLINE', name: 'LH경기남부지역본부 1층 대강당', address: '경기도 성남시 분당구 성남대로54번길 3' }] }, workspace, housing)
    expect(placed.reception.map(entry => [entry.extracted, entry.existing])).toEqual([[0, 0]])
    expect(placed.reception[0].cells.find(cell => cell.field === 'method')).toMatchObject({ value: 'VISIT', state: 'same' })
  })

  it('최신값으로 다시 비교해도 빼기 선택은 같은 접수처에만 남는다', () => {
    const lh = { name: 'LH 접수처', method: 'VISIT', address: '충주시 2', contact: null, url: null, guidance: null }
    const mail = { name: '우편 접수', method: 'MAIL', address: null, contact: null, url: null, guidance: null }
    const { review, workspace, housing } = withPlaces([lh, mail])
    const dropped = { ...review, reception: review.reception.map(entry => entry.existing === 0 ? { ...entry, include: false } : entry) }
    // 그사이 LH 접수처가 지워져 우편 접수가 첫 번째가 됐다. 순번 0의 빼기가 우편 접수로 옮겨가면 안 된다.
    const latest = { ...workspace, detail: { ...workspace.detail, data: { ...workspace.detail.data, receptionPlaces: [mail] as never } } }
    const rebased = rebaseReview(dropped, latest, housing)
    expect(rebased.reception.find(entry => entry.extracted === null)).toMatchObject({ existing: 0, include: true })
    // 우편 접수를 뺐다면 순번이 1에서 0으로 바뀌어도 이름·방식으로 이어받아 계속 뺀다.
    const mailDropped = { ...review, reception: review.reception.map(entry => entry.existing === 1 ? { ...entry, include: false } : entry) }
    expect(rebaseReview(mailDropped, latest, housing).reception.find(entry => entry.extracted === null)).toMatchObject({ existing: 0, include: false })
  })

  it('접수처 원소 형식이 틀려도 공급표까지 버리지 않고 순번을 지켜 20곳까지 읽는다', () => {
    const extraction = structuredClone(fixtures.gongju.extraction) as unknown as { data: Record<string, unknown> }
    delete extraction.data.receptionPlace
    extraction.data.receptionPlaces = ['잘못된 값', ...Array.from({ length: 22 }, (_, index) => ({ ...visitA, name: `현장 ${index}` }))]
    const read = readExtraction(JSON.stringify(extraction))
    // 잘못된 원소는 빈 접수처로 남아 뒤 접수처의 순번(근거·미확인 경로)이 밀리지 않는다.
    expect(read.ok && read.value.receptionPlaces.map(place => place.name ?? null)).toEqual([null, ...Array.from({ length: 19 }, (_, index) => `현장 ${index}`)])
    expect(read.ok && read.value.sheet.housingTypes.length).toBe(fixtures.gongju.extraction.data.supplySheet.housingTypes.length)

    const withEvidence = { ...extraction, evidence: [...(fixtures.gongju.extraction.evidence as { path: string }[]).filter(item => !item.path.startsWith('receptionPlace')), { path: 'receptionPlaces[1]', page: 3, quote: '현장 0 접수' }] }
    const { review } = scenario('gongju', withEvidence)
    const first = review.reception.find(entry => entry.extracted === 1)!
    expect(first.cells.find(cell => cell.field === 'name')?.evidence).toMatchObject({ page: 3 })
    expect(review.reception.find(entry => entry.extracted === 0)).toMatchObject({ include: false })
  })

  it('PDF 접수처가 기존과 같으면 접수처를 바꾼 항목으로 보내지 않는다', () => {
    const { review, workspace } = withPlaces([online, visitA, visitB])
    expect(review.reception.every(entry => entry.cells.every(cell => !cell.selected))).toBe(true)
    expect(assembleReview(review, workspace, evidence).fields).not.toContain('receptionPlaces')
  })

  it('접수처를 한 곳만 다루던 임시저장 검토를 첫 접수처로 읽고 그때 고른 칸 선택을 옮긴다', async () => {
    const { upgradeDraftReview } = await import('./review')
    const { review, workspace } = scenario('gongju')
    const cells = review.reception[0].cells.map(cell => ({ ...cell, path: cell.path.replace('receptionPlaces[0]', 'receptionPlace') }))
    const legacy = { ...review, reception: cells.map(cell => cell.field === 'name' ? editCell(cell, '직접 쓴 접수처') : cell),
      extraction: { ...review.extraction, receptionPlace: fixtures.gongju.extraction.data.receptionPlace, receptionPlaces: undefined,
        evidence: review.extraction.evidence.map(item => ({ ...item, path: item.path.replace('receptionPlaces[0]', 'receptionPlace') })) } } as unknown as typeof review
    const upgraded = upgradeDraftReview(legacy, workspace)
    expect(upgraded.extraction.receptionPlaces).toHaveLength(1)
    expect(upgraded.reception).toHaveLength(1)
    expect(upgraded.reception[0].cells.find(cell => cell.field === 'name')).toMatchObject({ path: 'receptionPlaces[0].name', mode: 'manual', value: '직접 쓴 접수처' })
    expect(upgraded.extraction.evidence.some(item => item.path.startsWith('receptionPlace.') || item.path === 'receptionPlace')).toBe(false)
    expect(upgradeDraftReview(upgraded, workspace)).toBe(upgraded)
  })
})

