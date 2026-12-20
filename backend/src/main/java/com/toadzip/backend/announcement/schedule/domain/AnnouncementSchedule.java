package com.toadzip.backend.announcement.schedule.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.persistence.ScheduleTypeConverter;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.global.persistence.LegacyEnumVarcharJdbcType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.Objects;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.JdbcType;

@Getter
@Entity
@Table(name = "announcement_schedules")
@NoArgsConstructor(access = PROTECTED)
public class AnnouncementSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "announcement_id", nullable = false)
    private Announcement announcement;

    @Column(nullable = false)
    @Convert(converter = ScheduleTypeConverter.class)
    @JdbcType(LegacyEnumVarcharJdbcType.class)
    private ScheduleType scheduleType;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private LocalDateTime startAt;

    @Column(nullable = false)
    private LocalDateTime endAt;

    @Column(nullable = false)
    private int displayOrder;

    private String sourceScheduleIdentifier;

    private String complexName;

    @Column(nullable = false)
    @ColumnDefault("false")
    private boolean adminModified;

    private AnnouncementSchedule(
            Announcement announcement,
            ScheduleType scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder
    ) {
        validateRequired(announcement, "공고");
        validateRequired(scheduleType, "일정유형");
        validateNotBlank(name, "일정명");
        validateRequired(startAt, "시작일시");
        validateRequired(endAt, "종료일시");
        validatePeriod(startAt, endAt);
        validateNonNegative(displayOrder, "표시순서");
        this.announcement = announcement;
        this.scheduleType = scheduleType;
        this.name = name;
        this.startAt = startAt;
        this.endAt = endAt;
        this.displayOrder = displayOrder;
    }

    public static AnnouncementSchedule create(
            Announcement announcement,
            ScheduleType scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder
    ) {
        return new AnnouncementSchedule(announcement, scheduleType, name, startAt, endAt, displayOrder);
    }

    public static AnnouncementSchedule createFromSource(
            Announcement announcement,
            String sourceScheduleIdentifier,
            ScheduleType scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder
    ) {
        return createFromSource(announcement, sourceScheduleIdentifier, scheduleType, name,
                startAt, endAt, displayOrder, null);
    }

    public static AnnouncementSchedule createFromSource(
            Announcement announcement,
            String sourceScheduleIdentifier,
            ScheduleType scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder,
            String complexName
    ) {
        AnnouncementSchedule schedule = create(announcement, scheduleType, name, startAt, endAt, displayOrder);
        schedule.sourceScheduleIdentifier = sourceScheduleIdentifier;
        schedule.complexName = normalizeComplexName(complexName);
        return schedule;
    }

    public boolean updateFromSource(
            ScheduleType scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder,
            String complexName
    ) {
        if (adminModified) { return false; }
        AnnouncementSchedule incoming = create(announcement, scheduleType, name, startAt, endAt, displayOrder);
        incoming.complexName = normalizeComplexName(complexName);
        if (hasSourceValues(scheduleType, name, startAt, endAt, complexName) && this.displayOrder == displayOrder) {
            return false;
        }
        this.scheduleType = incoming.scheduleType;
        this.name = incoming.name;
        this.startAt = incoming.startAt;
        this.endAt = incoming.endAt;
        this.displayOrder = incoming.displayOrder;
        this.complexName = incoming.complexName;
        return true;
    }

    /** 원천 값과 일정유형·이름·기간·단지명이 같다. 원천 순서로 매기는 표시 순서는 보지 않는다. */
    public boolean hasSourceValues(ScheduleType scheduleType, String name, LocalDateTime startAt, LocalDateTime endAt,
            String complexName) {
        return this.scheduleType == scheduleType
                && this.name.equals(name)
                && this.startAt.equals(startAt)
                && this.endAt.equals(endAt)
                && Objects.equals(this.complexName, normalizeComplexName(complexName));
    }

    private static String normalizeComplexName(String complexName) {
        if (complexName == null || complexName.isBlank()) {
            return null;
        }
        return complexName.strip();
    }

    public static AnnouncementSchedule create(
            Announcement announcement,
            String scheduleType,
            String name,
            LocalDateTime startAt,
            LocalDateTime endAt,
            int displayOrder
    ) {
        return create(announcement, ScheduleType.fromStoredValue(scheduleType), name, startAt, endAt, displayOrder);
    }

    public void reviseByAdmin(ScheduleType type, String name, LocalDateTime startAt, LocalDateTime endAt) {
        AnnouncementSchedule incoming = create(announcement, type, name, startAt, endAt, displayOrder);
        this.scheduleType = incoming.scheduleType;
        this.name = incoming.name;
        this.startAt = incoming.startAt;
        this.endAt = incoming.endAt;
        adminModified = true;
    }

    private void validateRequired(Object value, String fieldName) {
        if (value == null) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + "은 필수다.");
        }
    }

    private void validateNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + "은 음수일 수 없다.");
        }
    }

    /** 일정 종료는 시작보다 빠를 수 없다. 일정을 만들거나 고치기 전에 확인하는 쪽(PDF 보정 미리보기)도 같은 규칙을 쓴다. */
    public static void validatePeriod(LocalDateTime startAt, LocalDateTime endAt) {
        if (endAt.isBefore(startAt)) {
            throw new AdminDataInvalidException("일정 종료가 시작보다 빠릅니다.");
        }
    }
}
