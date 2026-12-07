package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.dto.correction.AnnouncementJsonCorrection.Event;
import com.toadzip.backend.announcement.dto.correction.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.announcement.dto.correction.AnnouncementJsonCorrection.Selection;
import com.toadzip.backend.announcement.dto.correction.AnnouncementJsonCorrection.Workspace;
import com.toadzip.backend.announcement.dto.correction.SupplyCorrection;
import com.toadzip.backend.announcement.dto.correction.SupplySheetInput;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementImportRequest.AnnouncementRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementImportRequest.ReceptionPlaceRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementImportRequest.ScheduleRequest;
import com.toadzip.backend.announcement.dto.request.AdminAnnouncementImportRequest.SourceRequest;
import com.toadzip.backend.announcement.domain.PdfComplexes;
import com.toadzip.backend.announcement.domain.SupplyQuota;
import com.toadzip.backend.announcement.domain.SupplyTargetGroup;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.domain.ScheduleType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingTypeAreas;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingTypeRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 기존 보정 미리보기에 전달할 변경안. 공급표가 이미 있거나 대상을 유일하게 연결할 수 없으면 운영자에게 남긴다. 공고문 PDF 단지가 어느
 * 단지인지는 관리자 화면과 같은 규칙({@link PdfComplexLinking})으로 정한다.
 */
@Component
@RequiredArgsConstructor
class PublicationCorrection {
    private final ObjectMapper json;
    private final HousingTypeRepository types;
    private final PdfComplexLinking complexLinking;

    /**
     * 워커가 쓴 추출 결과를 서버 보정 형식으로 읽는 경계다. 읽지 못한 값의 JDK·JSON 오류 문구는 운영자에게 보이지 않게 한다.
     * 단지·주택형을 찾는 조회의 DB 실패는 추출 결과의 문제가 아니므로 감싸지 않는다. 일시 오류면 다음 주기에 다시 판정한다.
     */
    Request prepare(Workspace workspace, JsonNode tree, OffsetDateTime at, long jobId) {
        try {
            return read(workspace, tree, at, jobId);
        } catch (PublicationHold | DataAccessException | TransactionException passed) {
            throw passed;
        } catch (RuntimeException unreadable) {
            throw new PublicationHold("추출 결과를 보정안으로 바꾸지 못했습니다. 원문과 추출값을 확인하세요.", unreadable);
        }
    }

    private Request read(Workspace workspace, JsonNode tree, OffsetDateTime at, long jobId) {
        var current = workspace.detail().data();
        var review = tree.path("publicationReview");
        var data = tree.path("data");
        var notice = data.path("announcement");
        var metadata = new AnnouncementRequest(current.name(),
                judged(RentalType.class, review, "rentalType", "임대유형 판정값을 확인할 수 없습니다."),
                judged(RecruitmentType.class, review, "recruitmentType", "모집유형 판정값을 확인할 수 없습니다."),
                current.agencyCode(), current.postedDate(), date(notice, "applicationStartDate"),
                date(notice, "applicationEndDate"), date(notice, "winnerAnnouncementDate"));
        require(current.postedDate() != null && current.postedDate().equals(date(notice, "postedDate")),
                "수집한 공고일과 PDF 모집공고일이 다릅니다.");
        require(!metadata.applicationEndDate().isBefore(metadata.applicationStartDate())
                && !metadata.winnerAnnouncementDate().isBefore(metadata.applicationEndDate()),
                "신청·발표 날짜 순서를 확인하세요.");
        List<ReceptionPlaceRequest> places = array(data, "receptionPlaces").stream()
                .map(item -> json.treeToValue(item, ReceptionPlaceRequest.class)).toList();
        List<ScheduleRequest> schedules = array(data, "schedules").stream()
                .map(item -> json.treeToValue(item, ScheduleRequest.class)).toList();
        // 이 필드가 생기기 전의 판정 결과에는 없다. 없으면 뺄 일정이 없는 것이다.
        Set<Integer> skipped = review.path("skippedSchedules").valueStream().map(JsonNode::asInt)
                .collect(Collectors.toSet());
        var selects = newSchedules(schedules, skipped, workspace.events());
        var source = new SourceRequest(current.originalUrl(), "pdf-job-" + jobId, at);
        var document = new AdminAnnouncementImportRequest("admin-announcement-import/v1", source, metadata, places,
                null, List.of(), schedules, List.of(), List.of());
        var sheet = sheet(workspace, data, metadata.rentalType());
        var correction = new SupplyCorrection.Request(UUID.randomUUID(), workspace.supply().snapshotToken(),
                "JEV 원문 대조 통과 · PDF 추출 #" + jobId, current.originalUrl(), null, sheet);
        var fields = new ArrayList<>(List.of("applicationStartDate", "applicationEndDate", "winnerAnnouncementDate",
                "rentalType", "recruitmentType"));
        if (!places.isEmpty() || !current.receptionPlaces().isEmpty()) {
            fields.add("receptionPlaces");
        }
        return new Request(workspace.snapshotToken(), document, fields, selects, List.of(), correction, List.of(),
                true);
    }

    /**
     * 수집한 일정은 이름이 고정이고 시각이 없어 공고문 일정과 글자 그대로 같을 수 없다. 그래서 기존 일정은 고치거나 지우지 않고,
     * 공고문 일정 가운데 기존 일정과 같은 일정이 아닌 것만 새 일정으로 더한다. 공고문에 똑같이 여러 번 적힌 일정은 한 번만 더한다.
     * 접수 기간과 발표일은 워커가 따로 확인하므로 일정 목록이 달라도 보류하지 않는다. 워커가 미확인이거나 근거가 원문에 없다고 본
     * 일정(skipped)은 공고를 보류하지 않고 그 일정만 더하지 않는다.
     */
    private static List<Selection> newSchedules(List<ScheduleRequest> schedules, Set<Integer> skipped,
            List<Event> existing) {
        var selections = new ArrayList<Selection>();
        var added = new HashSet<ScheduleRequest>();
        for (int index = 0; index < schedules.size(); index++) {
            ScheduleRequest schedule = schedules.get(index);
            if (skipped.contains(index)) {
                continue;
            }
            boolean known = existing.stream().anyMatch(event -> sameSchedule(event.data(), schedule));
            if (!known && added.add(schedule)) {
                selections.add(new Selection(index, null));
            }
        }
        return selections;
    }

    /** 같은 일정은 종류가 같거나 한쪽이 기타이고, 시각을 뺀 날짜 구간이 하루라도 겹치는 일정이다. */
    private static boolean sameSchedule(ScheduleRequest existing, ScheduleRequest fromPdf) {
        boolean comparableType = existing.scheduleType() == fromPdf.scheduleType()
                || existing.scheduleType() == ScheduleType.ETC || fromPdf.scheduleType() == ScheduleType.ETC;
        boolean overlapping = !fromPdf.startAt().toLocalDate().isAfter(existing.endAt().toLocalDate())
                && !existing.startAt().toLocalDate().isAfter(fromPdf.endAt().toLocalDate());
        return comparableType && overlapping;
    }

    private SupplySheetInput sheet(Workspace workspace, JsonNode data, RentalType rentalType) {
        var sheet = data.path("supplySheet");
        require(!workspace.supply().supplyConfirmed() && workspace.supply().sheet().housingTypes().isEmpty(),
                "기존 공급표가 있어 교체·삭제 검토가 필요합니다.");
        var housingTypes = array(sheet, "housingTypes");
        require(!housingTypes.isEmpty(), "공급표에 주택형이 없습니다.");
        var resolutions = pdfComplexes(workspace, data, housingTypes, rentalType);
        var rows = new ArrayList<SupplySheetInput.HousingType>();
        var seen = new HashSet<Long>();
        for (var row : housingTypes) {
            String pdfName = pdfName(row);
            var resolution = resolutions.get(pdfName);
            String name = resolution.name();
            Long complexId = resolution.housingComplexId();
            String type = row.required("name").asString();
            BigDecimal area = decimal(row, "exclusiveArea");
            var complexTypes = types.findAllByHousingComplexIdIn(List.of(complexId));
            var matches = complexTypes.stream()
                    .filter(t -> type.equals(t.getName()) && area != null && t.getExclusiveArea().compareTo(area) == 0)
                    .toList();
            if (matches.isEmpty()) {
                matches = HousingTypeAreas.areaOnlyPick(complexTypes, type, area, otherRows(housingTypes, row, pdfName))
                        .stream().toList();
            }
            require(matches.size() == 1 && seen.add(matches.getFirst().getId()),
                    "주택형·전용면적 연결 확인: " + name + " " + type);
            require(row.path("houseTypes").isEmpty(), "여러 세부 주택타입의 연결을 확인하세요: " + type);
            YearMonth month = yearMonth(row, "expectedMoveInMonth");
            rows.add(new SupplySheetInput.HousingType(key(row, "key"), null, null, name,
                    complexId, matches.getFirst().getId(), null, type, area, decimal(row, "supplyArea"),
                    month, null, null, rows.size()));
        }
        var targets = new ArrayList<SupplySheetInput.Target>();
        for (var row : array(sheet, "targets")) {
            var groups = array(row, "groups").stream().map(g -> SupplyTargetGroup.valueOf(g.asString())).toList();
            targets.add(new SupplySheetInput.Target(key(row, "key"), null, row.required("label").asString(),
                    row.path("applicationCondition").asString(null), groups, targets.size()));
        }
        var cells = new ArrayList<SupplySheetInput.Cell>();
        for (var row : array(sheet, "cells")) {
            cells.add(new SupplySheetInput.Cell(cell(row), null, key(row, "housingType"), key(row, "target"),
                    cells.size()));
        }
        var quotas = array(sheet, "quotas").stream().map(q -> new SupplySheetInput.Quota(
                SupplyQuota.Kind.valueOf(q.required("kind").asString()), q.required("count").asInt(),
                array(q, "members").stream().map(PublicationCorrection::cell).toList())).toList();
        require(!cells.isEmpty() && !quotas.isEmpty(), "공급대상·모집 수량이 없습니다.");
        var leases = array(sheet, "leaseTerms").stream().map(l -> new SupplySheetInput.Lease(
                decimal(l, "rentalDeposit"), decimal(l, "monthlyRent"), decimal(l, "convertedDeposit"),
                array(l, "members").stream().map(PublicationCorrection::cell).toList())).toList();
        var complexes = resolutions.values().stream().map(resolution -> new SupplySheetInput.Complex(resolution.name(),
                resolution.address(), resolution.totalHouseholdCount())).toList();
        return new SupplySheetInput(rows, targets, cells, quotas, leases, complexes);
    }

    private static String pdfName(JsonNode row) {
        return row.required("complexName").asString().strip();
    }

    private static List<HousingTypeAreas.Announced> otherRows(List<JsonNode> housingTypes, JsonNode row,
            String pdfName) {
        return housingTypes.stream()
                .filter(other -> other != row && pdfName.equals(pdfName(other)))
                .map(other -> new HousingTypeAreas.Announced(other.required("name").asString(),
                        decimal(other, "exclusiveArea")))
                .toList();
    }

    /**
     * 공급표 단지명(PDF 단지)별 단지 찾기 결과. 보류하는 경우: 주소가 있는 개요 단지가 공급표에 없다, 정본 공고 단지 이름을 알 수 없다,
     * 이름이 겹친다, SH·GH 공고다(관리자가 확정한다. 나중에 관리자 확정과 비교하도록 사유에 모든 단지의 규칙 제안을 적는다), LH 공고에서
     * 정해지지 않은 단지가 있다(LINKED가 아님. 그런 단지를 모두 사유에 적는다).
     */
    private Map<String, SupplyCorrection.ComplexResolution> pdfComplexes(Workspace workspace, JsonNode data,
            List<JsonNode> housingTypes, RentalType rentalType) {
        var overviews = data.path("complexes").valueStream().map(item -> new PdfComplexes.Overview(
                item.path("sourceComplexName").asString(""), item.path("address").asString(null),
                integer(item, "totalHouseholdCount"))).toList();
        var pdf = PdfComplexes.read(overviews, housingTypes.stream().map(PublicationCorrection::pdfName).toList());
        var found = complexLinking.resolve(workspace.detail().summary().id(), rentalType, pdf);
        require(found.missingFromSheet().isEmpty(),
                "공고문에는 있는데 공급표에 없는 단지가 있습니다: " + String.join(", ", found.missingFromSheet()));
        found.complexes().forEach(resolution -> require(resolution.name() != null,
                "정본 공고 단지 이름을 알 수 없습니다. 공급표에 단지명이 없고 공고문 개요에서도 찾지 못했습니다."));
        require(found.complexes().stream().map(SupplyCorrection.ComplexResolution::name).distinct().count()
                == found.complexes().size(), "공고문 단지 이름이 겹칩니다. 단지를 확인하세요.");
        var agency = workspace.detail().data().agencyCode();
        if (agency == AgencyCode.SH || agency == AgencyCode.GH) {
            throw new PublicationHold("SH·GH 공고의 단지는 관리자가 확정합니다. 단지를 확인하세요: " + found.complexes().stream()
                    .map(PublicationCorrection::proposal).collect(Collectors.joining(" / ")));
        }
        var unlinked = found.complexes().stream().filter(resolution -> !linked(resolution))
                .map(resolution -> resolution.name() + ": " + resolution.reason()).toList();
        require(unlinked.isEmpty(), String.join(" / ", unlinked));
        Map<String, SupplyCorrection.ComplexResolution> byName = new LinkedHashMap<>();
        found.complexes().forEach(resolution -> byName.put(resolution.sheetName(), resolution));
        return byName;
    }

    /**
     * SH·GH 단지는 마이홈 단지에만 있어 맞는지 알 수 없다. 관리자가 확정해야 공개한다(사용자 결정: 관리자 확인 후 공개).
     * 나중에 관리자 확정과 비교해 자동 연결을 켤지 정하도록 모든 PDF 단지의 규칙 결과를 사유에 남긴다.
     */
    private static String proposal(SupplyCorrection.ComplexResolution resolution) {
        return resolution.name() + " · " + (linked(resolution)
                ? "규칙 제안: " + resolution.housingComplexName() + "(#" + resolution.housingComplexId() + ")"
                : resolution.reason());
    }

    private static boolean linked(SupplyCorrection.ComplexResolution resolution) {
        return resolution.outcome() == SupplyCorrection.ComplexOutcome.LINKED;
    }

    static void require(boolean ok, String reason) {
        if (!ok) {
            throw new PublicationHold(reason);
        }
    }

    static List<JsonNode> array(JsonNode node, String field) {
        require(node.path(field).isArray(), field + " 목록을 확인할 수 없습니다.");
        return node.path(field).valueStream().toList();
    }

    /** 워커가 원문 대조를 통과시킨 유형. 없거나 서버가 모르는 값이면 보류한다. */
    private static <E extends Enum<E>> E judged(Class<E> kind, JsonNode review, String field, String missing) {
        String name = review.path(field).asString("");
        return Arrays.stream(kind.getEnumConstants()).filter(value -> value.name().equals(name)).findFirst()
                .orElseThrow(() -> new PublicationHold(missing));
    }

    private static LocalDate date(JsonNode node, String field) {
        return LocalDate.parse(node.required(field).asString());
    }

    private static String key(JsonNode node, String field) {
        return "new:" + node.required(field).asString();
    }

    private static String cell(JsonNode node) {
        return key(node, "housingType") + "-" + node.required("target").asString();
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        String text = node.path(field).asString(null);
        if (text == null) {
            return null;
        }
        return new BigDecimal(text);
    }

    private static Integer integer(JsonNode node, String field) {
        if (!node.path(field).isIntegralNumber()) {
            return null;
        }
        return node.path(field).asInt();
    }

    private static YearMonth yearMonth(JsonNode node, String field) {
        String text = node.path(field).asString(null);
        if (text == null) {
            return null;
        }
        return YearMonth.parse(text);
    }
}
