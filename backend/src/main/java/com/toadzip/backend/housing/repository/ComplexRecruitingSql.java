package com.toadzip.backend.housing.repository;

import com.toadzip.backend.announcement.complex.repository.AnnouncementComplexLinkSql;
import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import com.toadzip.backend.announcement.schedule.repository.ApplicationScheduleSql;
import com.toadzip.backend.announcement.schedule.repository.ScheduleScope;

final class ComplexRecruitingSql {
    private ComplexRecruitingSql() { }

    public static String predicate(String alias) {
        return """
            EXISTS (SELECT 1 FROM %s link JOIN announcements a ON a.id = link.announcement_id
                WHERE link.housing_complex_id = %s.id
                  AND a.admin_deleted = false AND a.release_status = 'PUBLISHED'
                  AND NOT EXISTS (SELECT 1 FROM announcements successor
                    WHERE successor.previous_announcement_id = a.id AND successor.admin_deleted = false
                      AND successor.release_status = 'PUBLISHED')
                  AND %s IN (%s, %s))
            """.formatted(AnnouncementComplexLinkSql.LINKS, alias,
                    ApplicationScheduleSql.status("a", ScheduleScope.complex(alias + ".id")),
                    ApplicationScheduleSql.literal(ApplicationStatus.BEFORE_APPLICATION),
                    ApplicationScheduleSql.literal(ApplicationStatus.APPLYING));
    }
}
