import { BookmarkProvider } from '../user/bookmarks/BookmarkProvider'
import { NotificationPushOnboarding } from './NotificationPushOnboarding'
import { Outlet, useLocation } from 'react-router'
import { NotificationInterestProvider } from './interest/NotificationInterest'
import { NotificationPushProvider } from './NotificationPushProvider'
import { NotificationInboxProvider } from './NotificationInboxProvider'
import { ConditionsProvider } from '../user/conditions/ConditionsProvider'
export function PublicNotificationLayout() {
  const location = useLocation()
  // 지역 알림 신청 창이 저장한 내 조건을 읽으므로 조건을 알림보다 바깥에 둔다.
  return <BookmarkProvider><ConditionsProvider><NotificationInterestProvider><NotificationInboxProvider navigationKey={location.key}><NotificationPushProvider><NotificationPushOnboarding /><Outlet /></NotificationPushProvider></NotificationInboxProvider></NotificationInterestProvider></ConditionsProvider></BookmarkProvider>
}
