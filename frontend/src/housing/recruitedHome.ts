import type { AnnouncementHome } from './publicHousing.ts'

/** 집 이름. 동이 있는 건물만 동을 앞에 붙인다. */
export function homeName(home: AnnouncementHome) {
  return [home.buildingDong && `${home.buildingDong}동`, `${home.unitNumber}호`].filter(Boolean).join(' ')
}

/** 집 이름 아래 한 줄. 건물 이름, 층, 방 수, 승강기, 성별 제한 가운데 목록에 있는 것만 잇는다. */
export function homeNote(home: AnnouncementHome, building: string | null = null) {
  return [building, home.floorLabel, home.roomCount && `방 ${home.roomCount}개`,
    home.elevatorInstalled && '승강기', home.genderLimit].filter(Boolean).join(' · ')
}
