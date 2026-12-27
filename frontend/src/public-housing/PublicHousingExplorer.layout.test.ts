/// <reference types="node" />

import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'

describe('public housing explorer layer order', () => {
  it('지도 필터를 지도 컨트롤 위에, 상세 패널을 필터 위에 둔다', () => {
    const stylesheet = readFileSync(
      resolve(process.cwd(), 'src/index.css'),
      'utf8',
    )

    expect(stylesheet).toMatch(
      /\.housing-map-filter\s*\{[\s\S]*?z-index:\s*200;/,
    )
    expect(stylesheet).toMatch(
      /\.housing-detail-layer\s*\{[^}]*?z-index:\s*300;/,
    )
    expect(stylesheet).not.toMatch(
      /@media \(max-width: 767px\)[\s\S]*?\.housing-detail-layer\s*\{[^}]*?z-index:\s*(?:[0-9]|[1-9][0-9]|1[0-9]{2}|2[0-9]{2});/,
    )
  })

  it('필터 form의 독립적인 높이 한도를 유지해 하단 적용 버튼을 클립하지 않는다', () => {
    const stylesheet = readFileSync(
      resolve(process.cwd(), 'src/index.css'),
      'utf8',
    )

    expect(stylesheet).not.toMatch(
      /\.housing-map-filter form\s*\{\s*max-height:\s*inherit;/,
    )
  })
})

describe('모바일 지도 위에 떠 있는 것들의 자리', () => {
  const css = (path: string) => readFileSync(resolve(process.cwd(), 'src', path), 'utf8')
  const controls = css('public-housing/map/CurrentLocationControl.module.css') + css('maps/naver/NaverMap.module.css')
  const notices = { install: css('install/MobileInstall.module.css'), feedback: css('feedback/FeedbackPrompt.module.css') }
  const zIndexes = (stylesheet: string, selector: string) => [...stylesheet.matchAll(new RegExp(`${selector}\\s*\\{[^}]*?z-index:\\s*(\\d+);`, 'g'))]
    .map((match) => Number(match[1]))

  it('현재 위치·확대·축소 버튼은 아래에 무엇이 떠 있든 한 묶음의 자리만 따른다', () => {
    // 버튼 자리를 다른 카드가 있는지에 따라 바꾸면, 카드가 바뀔 때마다 버튼이 오르내린다.
    expect(controls).not.toMatch(/:has\([^)]*card/)
    expect(controls).not.toMatch(/transition:[^;]*(?:bottom|top)/)
    expect(controls.match(/bottom: [^;]*--map-controls-bottom/g)?.length).toBeGreaterThanOrEqual(2)
    expect(controls).not.toMatch(/\.zoomControls\s*\{\s*display:\s*none/)
    // 화면 높이에 맞춰 띄우면 평소에 지도 한가운데로 올라간다. 아래 카드 바로 위에 둔다.
    expect(css('index.css')).toMatch(/--map-controls-bottom: calc\(var\(--explorer-bottom-card-gap\) \+ \d+px\);/)
    const conditional = css('index.css').match(/[^{}]*:has\([^{}]*\{[^{}]*\}/g) ?? []
    expect(conditional.filter((rule) => rule.includes('--map-controls-bottom:'))).toEqual([])
  })

  it('앱 설치와 의견 요청은 카드 자리를 그대로 쓰고, 다른 카드보다 앞이자 목록 시트보다 뒤에 뜬다', () => {
    const region = Math.max(...zIndexes(css('public-housing/regions/RegionBoundaryControl.module.css'), '\\.collapsed'))
    const recruiting = Math.max(...zIndexes(css('public-housing/home/RecruitingSummaryCard.module.css'), '\\.card'))
    const listSheet = Math.max(...zIndexes(css('index.css'), '\\.app-shell \\.housing-browse-panel'))
    for (const [notice, selector] of [[notices.install, '\\.floating'], [notices.feedback, '\\.prompt']] as const) {
      expect(notice).not.toMatch(/:has\([^)]*bottom-card/)
      expect(notice).toMatch(/bottom: [^;]*--explorer-bottom-card-gap/)
      const mobile = zIndexes(notice, selector).at(-1)!
      expect(mobile).toBeGreaterThan(Math.max(region, recruiting))
      expect(mobile).toBeLessThan(listSheet)
    }
  })
})
