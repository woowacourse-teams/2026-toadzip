package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.domain.ScheduleReminder;
import com.toadzip.backend.region.domain.RegionCode;
import java.util.List;
import java.util.Set;

/** 알림 이벤트를 누구에게 보낼지. 일정 알림은 schedule, 새로 지원 가능해진 공고 알림은 원공고 eligibleNoticeId만 채운다. */
public record NotificationAudienceSnapshot(String title, List<ComplexTarget> complexes, List<String> regions,
        ScheduleReminder schedule, Long eligibleNoticeId) {
    public NotificationAudienceSnapshot(String title, List<ComplexTarget> complexes, List<String> regions) {
        this(title, complexes, regions, null, null);
    }

    public static NotificationAudienceSnapshot schedule(String title, ScheduleReminder schedule) {
        return new NotificationAudienceSnapshot(title, List.of(), List.of(), schedule, null);
    }

    public static NotificationAudienceSnapshot eligibleNotice(long rootAnnouncementId) {
        return new NotificationAudienceSnapshot("", List.of(), List.of(), null, rootAnnouncementId);
    }

    public NotificationAudienceSnapshot {
        complexes = List.copyOf(complexes);
        regions = List.copyOf(regions);
    }

    /** 정정공고로도 나가는 알림. 단지·지역의 새 공고 알림은 원공고에만 낸다. */
    public boolean includesCorrections() {
        return schedule != null || eligibleNoticeId != null;
    }

    /** 일정 알림도 아니고 연결된 단지도 없으면 보낼 대상이 아직 없다. */
    public boolean hasNoTarget() {
        return schedule == null && complexes.isEmpty();
    }

    public boolean matchesRegion(Set<RegionCode> codes) {
        return complexes.stream().anyMatch(complex -> codes.stream()
                .anyMatch(code -> code.contains(complex.legalDongCode(), complex.cityCountyDistrictCode())));
    }

    public record ComplexTarget(long id, String provinceCode, String cityCountyDistrictCode, String legalDongCode) {
    }
}
