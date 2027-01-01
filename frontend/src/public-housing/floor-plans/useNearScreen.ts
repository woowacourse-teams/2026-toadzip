import { useEffect, useRef, useState } from 'react'

/** 요소가 화면 가까이 온 적이 있는지. 한 번 가까워지면 멀어져도 그대로다. */
export function useNearScreen<Element extends HTMLElement>() {
  const ref = useRef<Element>(null)
  const [near, setNear] = useState(typeof IntersectionObserver === 'undefined')

  useEffect(() => {
    if (near || !ref.current) return
    const observer = new IntersectionObserver((entries) => {
      if (entries.some(({ isIntersecting }) => isIntersecting)) setNear(true)
    }, { rootMargin: '200px 0px' })
    observer.observe(ref.current)
    return () => observer.disconnect()
  }, [near])

  return { ref, near }
}
