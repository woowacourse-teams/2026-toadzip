package com.toadzip.backend.notification.delivery.domain;

import com.toadzip.backend.notification.domain.ScheduleReminder;
import com.toadzip.backend.region.domain.RegionCode;
import java.util.List;
import java.util.Set;

public record NotificationAudienceSnapshot(String title, List<ComplexTarget> complexes, List<String> regions, ScheduleReminder schedule) {
    public NotificationAudienceSnapshot(String title, List<ComplexTarget> complexes, List<String> regions) {
        this(title, complexes, regions, null);
    }
    public NotificationAudienceSnapshot {
        complexes = List.copyOf(complexes);
        regions = List.copyOf(regions);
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
