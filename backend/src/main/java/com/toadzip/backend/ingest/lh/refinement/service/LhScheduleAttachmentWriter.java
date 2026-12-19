package com.toadzip.backend.ingest.lh.refinement.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementLifecycle;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.repository.AnnouncementScheduleRepository;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAnnouncementEnrichmentData;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAttachmentData;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhScheduleData;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH 상세 원천의 일정·첨부를 공고에 맞춘다. 원천 식별자가 같으면 고치고 없으면 만든다. 원천에 남지 않은 보강의
 * 값은 지우되, 원천이 비면 마지막 정상값을 남긴다.
 * 일정은 공고의 수명주기 상태가 반응을 고른다({@link Announcement#meetSource}). 원천을 따르지 않는 공고(확정 대기·확정)의 일정은 바꾸지
 * 않고, 원천 일정이 다르면 결과로 알려 원천 관찰({@link Announcement#observeSource})이 원천 검토로 표시하게 한다.
 */
@Component
@RequiredArgsConstructor
public class LhScheduleAttachmentWriter {

    private final AnnouncementScheduleRepository scheduleRepository;
    private final AnnouncementAttachmentRepository attachmentRepository;

    public Result write(Announcement announcement, LhAnnouncementEnrichmentData data) {
        Count schedules = writeSchedules(announcement, data.schedules(),
                replacedPanIds(data.schedules(), data.panId()));
        Count attachments = writeAttachments(announcement, data.attachments(),
                replacedPanIds(data.attachments(), data.panId()));
        return new Result(schedules.created(), schedules.updated(), attachments.created(), attachments.updated(),
                schedules.keptDiffers());
    }

    /** 원천에 남지 않은 보강의 값을 지울 LH 공고들이다. 원천이 비면 지우지 않는다. */
    private static Set<String> replacedPanIds(Collection<?> sources, String panId) {
        return sources.isEmpty() ? Set.of() : Set.of(panId);
    }

    private Count writeSchedules(Announcement announcement, List<LhScheduleData> sources, Set<String> replacedPanIds) {
        ScheduleRows rows = new ScheduleRows(announcement, sources, replacedPanIds);
        announcement.meetSource(rows);
        return rows.count;
    }

    /**
     * 원천 일정 행. 공고의 수명주기 상태가 반응을 고른다: 원천을 따르는 공고는 행을 원천에 맞추고, 따르지 않는 공고는 행을 지키며 원천과
     * 다른지를 결과로 알린다.
     */
    private final class ScheduleRows implements AnnouncementLifecycle.SourceChange {

        private final Announcement announcement;
        private final List<LhScheduleData> sources;
        private final Set<String> replacedPanIds;
        private final List<AnnouncementSchedule> storedSchedules;
        private final Map<String, AnnouncementSchedule> stored = new HashMap<>();
        private Count count = new Count(0, 0, false);

        private ScheduleRows(Announcement announcement, List<LhScheduleData> sources, Set<String> replacedPanIds) {
            this.announcement = announcement;
            this.sources = sources;
            this.replacedPanIds = replacedPanIds;
            this.storedSchedules = scheduleRepository.findAllByAnnouncement(announcement);
            for (AnnouncementSchedule schedule : storedSchedules) {
                if (schedule.getSourceScheduleIdentifier() != null) {
                    stored.put(schedule.getSourceScheduleIdentifier(), schedule);
                }
            }
        }

        @Override
        public boolean differs() {
            return schedulesDiffer(storedSchedules, stored, sources, replacedPanIds);
        }

        @Override
        public boolean follow() {
            Set<String> retained = new HashSet<>();
            int created = 0;
            int updated = 0;
            int order = 1;
            for (LhScheduleData source : sources) {
                retained.add(source.sourceIdentifier());
                AnnouncementSchedule schedule = stored.get(source.sourceIdentifier());
                if (schedule == null) {
                    scheduleRepository.save(AnnouncementSchedule.createFromSource(
                            announcement, source.sourceIdentifier(), source.type(), source.name(),
                            source.startAt(), source.endAt(), order++, source.complexName()
                    ));
                    created++;
                    continue;
                }
                if (schedule.updateFromSource(
                        source.type(), source.name(), source.startAt(), source.endAt(), order++, source.complexName())) {
                    updated++;
                }
            }
            List<AnnouncementSchedule> staleSchedules = storedSchedules.stream()
                    .filter(schedule -> stale(schedule.getSourceScheduleIdentifier(), schedule.isAdminModified(),
                            replacedPanIds, retained))
                    .toList();
            scheduleRepository.deleteAll(staleSchedules);
            count = new Count(created, updated, false);
            return created > 0 || updated > 0 || !staleSchedules.isEmpty();
        }

        @Override
        public void requireReview() {
            count = new Count(0, 0, true);
        }
    }

    /** 원천 일정이 만들거나 고치거나 지울 행이 있다. 관리자가 고친 행은 관리자 값이라 비교하지 않는다. */
    private static boolean schedulesDiffer(List<AnnouncementSchedule> storedSchedules,
            Map<String, AnnouncementSchedule> stored, List<LhScheduleData> sources, Set<String> replacedPanIds) {
        Set<String> retained = new HashSet<>();
        for (LhScheduleData source : sources) {
            retained.add(source.sourceIdentifier());
            AnnouncementSchedule schedule = stored.get(source.sourceIdentifier());
            if (schedule == null) {
                return true;
            }
            if (!schedule.isAdminModified() && !schedule.hasSourceValues(source.type(), source.name(),
                    source.startAt(), source.endAt(), source.complexName())) {
                return true;
            }
        }
        return storedSchedules.stream().anyMatch(schedule -> stale(schedule.getSourceScheduleIdentifier(),
                schedule.isAdminModified(), replacedPanIds, retained));
    }

    private Count writeAttachments(Announcement announcement, List<LhAttachmentData> sources,
            Set<String> replacedPanIds) {
        List<AnnouncementAttachment> storedAttachments = attachmentRepository.findAllByAnnouncement(announcement);
        Map<String, AnnouncementAttachment> stored = new HashMap<>();
        for (AnnouncementAttachment attachment : storedAttachments) {
            if (attachment.getSourceAttachmentIdentifier() != null) {
                stored.put(attachment.getSourceAttachmentIdentifier(), attachment);
            }
        }
        Set<String> retained = new HashSet<>();
        int created = 0;
        int updated = 0;
        int order = 1;
        for (LhAttachmentData source : sources) {
            retained.add(source.sourceIdentifier());
            AnnouncementAttachment attachment = stored.get(source.sourceIdentifier());
            if (attachment == null) {
                attachmentRepository.save(AnnouncementAttachment.createFromSource(
                        announcement, source.sourceIdentifier(), source.name(), source.type(), source.url(), order++
                ));
                created++;
                continue;
            }
            if (attachment.updateFromSource(source.name(), source.type(), source.url(), order++)) {
                updated++;
            }
        }
        attachmentRepository.deleteAll(storedAttachments.stream()
                .filter(attachment -> stale(attachment.getSourceAttachmentIdentifier(), attachment.isAdminModified(),
                        replacedPanIds, retained))
                .toList());
        return new Count(created, updated, false);
    }

    private static boolean stale(String sourceIdentifier, boolean adminModified, Set<String> replacedPanIds,
            Set<String> retained) {
        return LhOwnedValues.ownedFrom(sourceIdentifier, adminModified, replacedPanIds)
                && !retained.contains(sourceIdentifier);
    }

    /** @param keptDiffers 원천을 따르지 않는 공고가 지키는 행이 원천과 다르다 */
    private record Count(int created, int updated, boolean keptDiffers) {
    }

    /** @param keptRowsDiffer 원천을 따르지 않는 공고가 지키는 일정 행이 원천과 달라 원천 검토로 알려야 한다 */
    public record Result(int createdSchedules, int updatedSchedules, int createdAttachments, int updatedAttachments,
            boolean keptRowsDiffer) {
    }
}
