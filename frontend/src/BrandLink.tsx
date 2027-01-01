import { Link } from 'react-router'

type BrandLinkProps = {
  to?: string
  label?: string
}

export function BrandLink({ to = '/explore', label = '공공주택 복덕방 홈' }: BrandLinkProps) {
  return (
    <Link className="brand-link" to={to} aria-label={label}>
      <img className="brand-logo" src="/logo-bok-search.svg" alt="" />
    </Link>
  )
}
