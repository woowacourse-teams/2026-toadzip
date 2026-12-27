package com.toadzip.backend.ingest.lh.translation;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.AnnouncementNameClassification;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.home.domain.HomeListFile;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAnnouncementEnrichmentData;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhScheduleData;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.ComplexHint;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule;
import com.toadzip.backend.ingest.refinement.domain.RevisionRule.Marker;
import com.toadzip.backend.ingest.refinement.service.AgencyAnnouncementTranslator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * LH 공고목록·상세를 공고 값으로 번역한다. 원천만 보고 기존 공고 값을 넣지 않으며, 원천에 없는 값은 null(모름)이다. 공고에 어떻게
 * 반영할지는 공고가 정한다.
 */
@Component
@RequiredArgsConstructor
public class LhAnnouncementTranslator implements AgencyAnnouncementTranslator<LhAnnouncementSource> {

    /** LH 공고목록은 공고명 앞의 `[정정공고]`, `[취소공고]`로 정정과 취소를 나눈다. 원공고 후보에 기간을 두지 않는다. */
    public static final RevisionRule REVISION_RULE = new RevisionRule(List.of(
            Marker.correction("^\\s*\\[정정공고\\]\\s*"), Marker.cancellation("^\\s*\\[취소공고\\]\\s*")), null);

    private static final String COMPLEX_DATASET = "COMPLEX";

    private final LhAnnouncementEnrichmentMapper mapper;

    /**
     * 공고목록 행과 상세 행으로 원천을 만든다. 상세 값의 형식이 틀리면 {@link LhAnnouncementEnrichmentRejectedException}을 던진다.
     */
    public LhAnnouncementSource source(LhAnnouncementCatalogSourceView catalog,
            List<LhAnnouncementDetailSourceView> details) {
        return new LhAnnouncementSource(catalog, details, mapper.map(catalog.getPanId(), details));
    }

    /**
     * 공급유형을 정할 수 있는 원천만 번역하므로 번역한 {@code snapshot.supplyType()}은 null이 아니다. 매입임대는 모집하는 집을 주택목록에서만
     * 알 수 있어, 주택목록을 첨부하지 않은 공고로는 새 공고를 시작하지 않는다.
     */
    @Override
    public Optional<AgencyAnnouncementTranslation> translate(LhAnnouncementSource source) {
        LhAnnouncementCatalogSourceView catalog = source.catalog();
        Optional<RentalType> supplyType = LhRentalTypes.productType(catalog.getAnnouncementTypeCode(),
                catalog.getSupplyInfoTypeCode());
        if (supplyType.isEmpty()) {
            return Optional.empty();
        }
        // LH 첨부는 게시판 첨부가 아니라 일정과 함께 원천 행으로 맞추므로 넘기지 않는다.
        return Optional.of(new AgencyAnnouncementTranslation(SourceKey.of(AgencyCode.LH, catalog.getPanId()),
                snapshot(catalog, source.rows(), supplyType.get()), null, detailComplexes(source.details()),
                supplyType.get() == RentalType.PURCHASED_RENTAL && !hasHomeList(source)));
    }

    private static boolean hasHomeList(LhAnnouncementSource source) {
        return source.rows().attachments().stream().anyMatch(attachment -> HomeListFile.isNamed(attachment.name()));
    }

    @Override
    public AgencyCode agency() {
        return AgencyCode.LH;
    }

    @Override
    public RevisionRule revisionRule() {
        return REVISION_RULE;
    }

    private AgencyAnnouncementSnapshot snapshot(LhAnnouncementCatalogSourceView catalog,
            LhAnnouncementEnrichmentData rows, RentalType supplyType) {
        String name = Optional.ofNullable(catalog.getAnnouncementName()).filter(text -> !text.isBlank()).orElse(null);
        String url = Optional.ofNullable(catalog.getDetailUrl()).filter(text -> !text.isBlank()).orElse(null);
        LocalDate start = applicationDate(rows, LhScheduleData::startAt, Comparator.naturalOrder()).orElse(null);
        LocalDate end = applicationDate(rows, LhAnnouncementTranslator::endOf, Comparator.reverseOrder())
                .or(catalog::closingLocalDate).orElse(null);
        return new AgencyAnnouncementSnapshot(name, catalog.noticeLocalDate().orElse(null), url, supplyType,
                name == null ? null : AnnouncementNameClassification.recruitmentType(name),
                new AgencyAnnouncementSnapshot.Schedule(start, end, winnerDate(rows).orElse(null)),
                rows.correctionReason(), fingerprintValues(catalog, supplyType, rows));
    }

    private static Optional<LocalDate> applicationDate(LhAnnouncementEnrichmentData rows,
            Function<LhScheduleData, LocalDateTime> date, Comparator<LocalDate> order) {
        return rows.schedules().stream().filter(schedule -> schedule.type() == ScheduleType.APPLICATION)
                .map(date).filter(Objects::nonNull).map(LocalDateTime::toLocalDate).min(order);
    }

    private static LocalDateTime endOf(LhScheduleData schedule) {
        return Objects.requireNonNullElse(schedule.endAt(), schedule.startAt());
    }

    private static Optional<LocalDate> winnerDate(LhAnnouncementEnrichmentData rows) {
        return rows.schedules().stream().filter(schedule -> schedule.type() == ScheduleType.WINNER_ANNOUNCEMENT)
                .map(LhScheduleData::startAt).filter(Objects::nonNull).map(LocalDateTime::toLocalDate)
                .min(Comparator.naturalOrder());
    }

    /**
     * 공고가 지키는 LH 원천 값이다. 원천에 없어 공고 값으로 채운 값은 넣지 않아, 관리자가 공고 값을 고쳐도 원천 지문은 그대로다. 일정은 원천
     * 순서·식별자를 빼고 값만 정렬해, 순서만 바뀐 일정은 같은 원천으로 본다.
     */
    private static List<String> fingerprintValues(LhAnnouncementCatalogSourceView catalog, RentalType supplyType,
            LhAnnouncementEnrichmentData rows) {
        List<String> parts = new ArrayList<>();
        parts.add(String.join("\u001f", String.valueOf(catalog.getAnnouncementName()),
                String.valueOf(catalog.noticeLocalDate().orElse(null)), String.valueOf(catalog.getDetailUrl()),
                String.valueOf(supplyType)));
        // 마감일은 접수 일정이 없을 때만 접수 종료일로 쓰므로 그때만 원천 값이다.
        if (rows.schedules().stream().noneMatch(schedule -> schedule.type() == ScheduleType.APPLICATION)) {
            parts.add(String.valueOf(catalog.closingLocalDate().orElse(null)));
        }
        rows.schedules().stream()
                .map(schedule -> String.join("\u001f", String.valueOf(schedule.type()), schedule.name(),
                        String.valueOf(schedule.startAt()), String.valueOf(schedule.endAt()), schedule.complexName()))
                .sorted()
                .forEach(parts::add);
        return parts;
    }

    /** 준비 단지 힌트. 같은 단지의 상세 행 중 도로명 주소·세대수가 있는 첫 값을 쓴다. 상세 행의 일부만 주소를 가진다. */
    private static List<ComplexHint> detailComplexes(List<LhAnnouncementDetailSourceView> details) {
        Map<String, ComplexHint> complexes = new LinkedHashMap<>();
        for (LhAnnouncementDetailSourceView row : details) {
            if (!COMPLEX_DATASET.equals(row.getDatasetType()) || row.getComplexName() == null
                    || row.getComplexName().isBlank()) {
                continue;
            }
            Integer total = count(row.getTotalUnitCount());
            complexes.merge(row.getComplexName(), new ComplexHint(row.getComplexName(), row.getAddress(), total),
                    (first, second) -> new ComplexHint(first.name(),
                            Objects.requireNonNullElse(first.address(), second.address()),
                            Objects.requireNonNullElse(first.totalHouseholdCount(), second.totalHouseholdCount())));
        }
        return List.copyOf(complexes.values());
    }

    private static Integer count(String value) {
        if (value == null || !value.strip().matches("[0-9]{1,9}")) {
            return null;
        }
        return Integer.valueOf(value.strip());
    }
}
