package com.toadzip.backend.ingest.lh.translation;

import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.refinement.domain.LhSourceIdentifier;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class LhAnnouncementEnrichmentMapper {

    private final LhAnnouncementValueParser parser = new LhAnnouncementValueParser();

    public LhAnnouncementEnrichmentData map(
            String panId,
            List<LhAnnouncementDetailSourceView> details
    ) {
        List<LhScheduleData> schedules = new ArrayList<>();
        List<LhAttachmentData> attachments = new ArrayList<>();
        String correctionReason = null;
        for (LhAnnouncementDetailSourceView detail : details) {
            if ("ETC_INFO".equals(detail.getDatasetType()) && detail.getCorrectionReason() != null) {
                correctionReason = detail.getCorrectionReason();
            }
            if ("SCHEDULE".equals(detail.getDatasetType())) {
                schedules.addAll(schedulesOf(panId, detail));
            }
            if ("ANNOUNCEMENT_FILE".equals(detail.getDatasetType())) {
                attachments.add(attachmentOf(panId, detail));
            }
        }
        return new LhAnnouncementEnrichmentData(panId, correctionReason, schedules, attachments);
    }

    private List<LhScheduleData> schedulesOf(String panId, LhAnnouncementDetailSourceView source) {
        List<LhScheduleData> schedules = new ArrayList<>();
        addApplication(schedules, panId, source);
        addDate(
                schedules,
                panId,
                source,
                ScheduleType.ETC,
                "서류제출 대상자 발표",
                source.getDocumentTargetAnnouncementDate()
        );
        addDate(schedules, panId, source, ScheduleType.WINNER_ANNOUNCEMENT, "당첨자 발표",
                source.getWinnerAnnouncementDate());
        addRange(
                schedules, panId, source, ScheduleType.DOCUMENT_SUBMISSION, "서류제출",
                source.getDocumentSubmissionBeginDate(), source.getDocumentSubmissionEndDate()
        );
        addContract(schedules, panId, source);
        return schedules;
    }

    /** 계약은 부가 일정이라 시작·종료 중 하나가 미정(9999.12.31 등)이면 그 일정만 빼고 공고는 정제한다. */
    private void addContract(List<LhScheduleData> schedules, String panId, LhAnnouncementDetailSourceView source) {
        if (parser.unavailable(source.getContractBeginDate()) || parser.unavailable(source.getContractEndDate())) {
            return;
        }
        addRange(schedules, panId, source, ScheduleType.CONTRACT, "계약",
                source.getContractBeginDate(), source.getContractEndDate());
    }

    private void addApplication(List<LhScheduleData> schedules, String panId, LhAnnouncementDetailSourceView source) {
        if (!parser.unavailable(source.getApplicationPeriod())) {
            addRange(schedules, panId, source, ScheduleType.APPLICATION, "접수", source.getApplicationPeriod());
            return;
        }
        addRange(schedules, panId, source, ScheduleType.APPLICATION, "접수",
                source.getApplicationBeginDate(), source.getApplicationEndDate());
    }

    private void addRange(
            List<LhScheduleData> schedules,
            String panId,
            LhAnnouncementDetailSourceView source,
            ScheduleType type,
            String name,
            String range
    ) {
        if (parser.unavailable(range)) {
            return;
        }
        List<LocalDateTime> values = parser.dateTimes(range, name);
        if (values.size() < 2) {
            throw parser.invalid(name + " 기간의 시작·종료 시각을 해석할 수 없습니다.");
        }
        schedules.add(schedule(panId, source, type, name, values.getFirst(), values.get(1)));
    }

    private void addRange(
            List<LhScheduleData> schedules,
            String panId,
            LhAnnouncementDetailSourceView source,
            ScheduleType type,
            String name,
            String begin,
            String end
    ) {
        if (parser.unavailable(begin) && parser.unavailable(end)) {
            return;
        }
        if (parser.unavailable(begin)) {
            throw parser.invalid(name + " 시작 시각이 없습니다.");
        }
        if (parser.unavailable(end)) {
            throw parser.invalid(name + " 종료 시각이 없습니다.");
        }
        schedules.add(schedule(
                panId,
                source,
                type,
                name,
                parser.dateTime(begin, name + " 시작"),
                parser.dateTime(end, name + " 종료")
        ));
    }

    private void addDate(
            List<LhScheduleData> schedules,
            String panId,
            LhAnnouncementDetailSourceView source,
            ScheduleType type,
            String name,
            String value
    ) {
        if (!parser.unavailable(value)) {
            LocalDateTime at = parser.dateTime(value, name);
            schedules.add(schedule(panId, source, type, name, at, at));
        }
    }

    private LhScheduleData schedule(
            String panId,
            LhAnnouncementDetailSourceView source,
            ScheduleType type,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt
    ) {
        if (endAt.isBefore(startAt)) {
            throw parser.invalid(name + " 종료 시각이 시작 시각보다 빠릅니다.");
        }
        return new LhScheduleData(
                identifier(panId, "SCHEDULE", source.getSourceOrder(), type.name()), type, name, startAt, endAt,
                source.getComplexName()
        );
    }

    private LhAttachmentData attachmentOf(String panId, LhAnnouncementDetailSourceView source) {
        if (parser.blank(source.getName())) {
            throw parser.invalid("첨부파일명이 없습니다.");
        }
        if (parser.blank(source.getUrl())) {
            throw parser.invalid("첨부파일 URL이 없습니다.");
        }
        return new LhAttachmentData(
                identifier(panId, "ANNOUNCEMENT_FILE", source.getSourceOrder(), null), source.getName(),
                attachmentTypeOf(source.getKind()), source.getUrl()
        );
    }

    private AttachmentType attachmentTypeOf(String kind) {
        if (kind != null && kind.contains("취소")) {
            return AttachmentType.CANCELLATION;
        }
        if (kind != null && kind.contains("정정")) {
            return AttachmentType.CORRECTION;
        }
        if (kind != null && kind.contains("공고")) {
            return AttachmentType.ANNOUNCEMENT;
        }
        return AttachmentType.REFERENCE;
    }

    private String identifier(String panId, String datasetType, Integer sourceOrder, String suffix) {
        String identifier = LhSourceIdentifier.source(panId, datasetType, sourceOrder);
        if (suffix == null) {
            return identifier;
        }
        return identifier + ":" + suffix;
    }

    public record LhAnnouncementEnrichmentData(
            String panId,
            String correctionReason,
            List<LhScheduleData> schedules,
            List<LhAttachmentData> attachments
    ) {
    }

    public record LhScheduleData(
            String sourceIdentifier,
            ScheduleType type,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            String complexName
    ) {
    }

    public record LhAttachmentData(String sourceIdentifier, String name, AttachmentType type, String url) {
    }

}
