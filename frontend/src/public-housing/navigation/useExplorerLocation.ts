import { useCallback, useLayoutEffect, useMemo, useRef } from 'react'
import { useLocation, useNavigate, type NavigateFunction, type NavigateOptions, type To } from 'react-router'
import { toExplorerQueryLocation, toPublicLocation } from '../../explorer-location/detailLocation.ts'

/** 지도 화면은 상세·지역 주소(`/complexes/1`, `/regions/11140`)도 `/explore?…` 쿼리로 읽는다. */
export function useExplorerLocation() {
  const location = useLocation()
  return useMemo(() => toExplorerQueryLocation(location), [location])
}

/** 지도 화면이 만든 `/explore?…` 이동을 주소창에는 상세·지역 주소로 남긴다. */
export function useExplorerNavigate(): NavigateFunction {
  const navigate = useNavigate()
  const location = useLocation()
  // 라우터는 경로가 바뀔 때마다 이동 함수를 새로 준다. 그대로 쓰면 마이페이지에 다녀오기만 해도 상세를 다시 불러오므로 늘 같은 함수를 쓴다.
  const current = useRef({ navigate, location })
  useLayoutEffect(() => { current.current = { navigate, location } }, [navigate, location])
  return useCallback((to: To | number, options?: NavigateOptions) => {
    const { navigate, location } = current.current
    if (typeof to === 'number') return navigate(to)
    return navigate(toPublicTo(to, toExplorerQueryLocation(location).pathname, location), options)
  }, []) as NavigateFunction
}

function toPublicTo(to: To, explorerPathname: string, current: { pathname: string; search: string }): To {
  if (typeof to === 'string') {
    const url = new URL(to, 'http://explorer.invalid' + explorerPathname)
    const next = toPublicLocation({ pathname: url.pathname, search: url.search }, current)
    return next.pathname + next.search + url.hash
  }
  const next = toPublicLocation({ pathname: to.pathname ?? explorerPathname, search: to.search ?? '' }, current)
  return { ...to, pathname: next.pathname, search: next.search }
}
