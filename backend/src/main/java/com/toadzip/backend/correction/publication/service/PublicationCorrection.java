package com.toadzip.backend.correction.publication.service;

import static com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.pickHousingType;
import static com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.verifyComplexes;
import static com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.verifyNewHousingType;
import static com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.verifyScheduleOrder;
import static com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.verifySupplySheetEmpty;

import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.AnnouncementRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ReceptionPlaceRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.ScheduleRequest;
import com.toadzip.backend.announcement.registration.dto.AdminAnnouncementImportRequest.SourceRequest;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.announcement.supply.domain.SupplyQuota;
import com.toadzip.backend.announcement.supply.domain.SupplyTargetGroup;
import com.toadzip.backend.announcement.supply.dto.SupplySheetInput;
import com.toadzip.backend.correction.apply.domain.PdfComplexes;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Event;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Selection;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Workspace;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexOutcome;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolution;
import com.toadzip.backend.correction.apply.dto.SupplyCorrection.ComplexResolutions;
import com.toadzip.backend.correction.apply.service.LotParcels;
import com.toadzip.backend.correction.apply.service.PdfComplexLinking;
import com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.NoticeComplex;
import com.toadzip.backend.correction.publication.domain.PublicationHold;
import com.toadzip.backend.housing.domain.HousingType;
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
 * 단지인지는 관리자 화면과 같은 규칙({@link PdfComplexLinking})으로 정하고, 등록된 단지가 없으면 {@link NewComplexRegistration}으로
 * 등록한 뒤 잇는다.
 */
@Component
@RequiredArgsConstructor
class PublicationCorrection {
    private final ObjectMapper json;
    private final HousingTypeRepository types;
    private final PdfComplexLinking complexLinking;
    private final NewComplexRegistration newComplexes;

    /** 보정 변경안과, 변경안을 만들면서 새로 등록한 단지의 이름. */
    record Proposal(Request request, List<String> registeredComplexes) { }

    /**
     * 판정 트랜잭션을 열기 전에 외부 주소 검색으로 찾아 둔 것. parcels는 지번으로 적힌 단지 주소의 필지, newPlaces는 새로 등록할 단지의
     * 위치다.
     */
    record Located(LotParcels parcels, NewComplexPlaces newPlaces) {

        /** 검색을 쓰지 못해 위치를 모르는 주소가 있는지. 나중에 다시 찾으면 판정이 달라질 수 있다. */
        boolean unavailable() {
            return parcels.unavailable() || newPlaces.unavailable();
        }
    }

    /**
     * 워커가 쓴 추출 결과를 서버 보정 형식으로 읽는 경계다. 읽지 못한 값의 JDK·JSON 오류 문구는 운영자에게 보이지 않게 한다.
     * 단지·주택형을 찾는 조회의 DB 실패는 추출 결과의 문제가 아니므로 감싸지 않는다. 일시 오류면 다음 주기에 다시 판정한다.
     * 등록된 단지가 없는 공고문 단지는 여기서 등록하므로 판정을 되돌리면 등록한 단지도 되돌려지게 판정 트랜잭션 안에서 부른다. 그 단지의
     * 위치를 아직 찾아 두지 않았으면 {@link NewComplexesFound}를 던진다.
     */
    Proposal prepare(Workspace workspace, JsonNode tree, OffsetDateTime at, long jobId, Located located) {
        try {
            return read(workspace, tree, at, jobId, located);
        } catch (PublicationHold | DataAccessException | TransactionException passed) {
            throw passed;
        } catch (RuntimeException unreadable) {
            throw new PublicationHold("추출 결과를 보정안으로 바꾸지 못했습니다. 원문과 추출값을 확인하세요.", unreadable);
        }
    }

    /**
     * 공고문 단지 개요 주소와 준비 단지 주소 가운데 지번으로 적힌 주소의 필지를 주소 검색으로 찾아 둔다. 외부 호출이라 판정
     * 트랜잭션을 열기 전에 부르고 결과를 {@link #prepare}에 넘긴다. 추출 결과의 형식은 여기서 따지지 않고 읽히는 주소만 본다.
     */
    LotParcels lookUpParcels(long announcementId, JsonNode tree) {
        List<String> addresses = tree.path("data").path("complexes").valueStream()
                .map(item -> item.path("address").asString(null)).toList();
        return complexLinking.lookUpParcels(announcementId, addresses);
    }

    private Proposal read(Workspace workspace, JsonNode tree, OffsetDateTime at, long jobId, Located located) {
        var current = workspace.detail().data();
        var review = tree.path("publicationReview");
        var data = tree.path("data");
        var notice = data.path("announcement");
        var metadata = new AnnouncementRequest(current.name(),
                judged(RentalType.class, review, "rentalType", "임대유형 판정값을 확인할 수 없습니다."),
                judged(RecruitmentType.class, review, "recruitmentType", "모집유형 판정값을 확인할 수 없습니다."),
                current.agencyCode(), current.postedDate(), date(notice, "applicationStartDate"),
                date(notice, "applicationEndDate"), date(notice, "winnerAnnouncementDate"));
        verifyScheduleOrder(metadata.applicationStartDate(), metadata.applicationEndDate(),
                metadata.winnerAnnouncementDate());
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
        var housingTypes = suppliedHousingTypes(workspace, data);
        var complexes = pdfComplexes(workspace, data, housingTypes, metadata.rentalType(), located);
        var sheet = sheet(data, housingTypes, complexes);
        var correction = new SupplyCorrection.Request(UUID.randomUUID(), workspace.supply().snapshotToken(),
                "JEV 원문 대조 통과 · PDF 추출 #" + jobId, current.originalUrl(), null, sheet);
        var fields = new ArrayList<>(List.of("applicationStartDate", "applicationEndDate", "winnerAnnouncementDate",
                "rentalType", "recruitmentType"));
        if (!places.isEmpty() || !current.receptionPlaces().isEmpty()) {
            fields.add("receptionPlaces");
        }
        var request = new Request(workspace.snapshotToken(), document, fields, selects, List.of(), correction,
                List.of(), true);
        return new Proposal(request, List.copyOf(complexes.registered().values()));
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

    private static List<JsonNode> suppliedHousingTypes(Workspace workspace, JsonNode data) {
        verifySupplySheetEmpty(workspace.supply().supplyConfirmed(),
                !workspace.supply().sheet().housingTypes().isEmpty());
        var housingTypes = array(data.path("supplySheet"), "housingTypes");
        require(!housingTypes.isEmpty(), "공급표에 주택형이 없습니다.");
        return housingTypes;
    }

    private SupplySheetInput sheet(JsonNode data, List<JsonNode> housingTypes, Complexes pdfComplexes) {
        var sheet = data.path("supplySheet");
        var resolutions = pdfComplexes.bySheetName();
        var rows = new ArrayList<SupplySheetInput.HousingType>();
        var seen = new HashSet<Long>();
        var newTypes = new HashSet<String>();
        for (var row : housingTypes) {
            String pdfName = pdfName(row);
            var resolution = resolutions.get(pdfName);
            String name = resolution.name();
            Long complexId = resolution.housingComplexId();
            String type = row.required("name").asString();
            BigDecimal area = decimal(row, "exclusiveArea");
            boolean severalHouseTypes = !row.path("houseTypes").isEmpty();
            Long housingTypeId = null;
            if (pdfComplexes.registered().containsKey(complexId)) {
                // 방금 등록한 단지에는 주택형이 없다. 주택형을 비워 두면 보정이 공고문의 이름과 전용면적으로 만든다.
                verifyNewHousingType(newTypes, area, severalHouseTypes, name, type);
            } else {
                housingTypeId = pickHousingType(matchingTypeIds(complexId, type, area,
                        otherRows(housingTypes, row, pdfName)), seen, severalHouseTypes, name, type);
            }
            YearMonth month = yearMonth(row, "expectedMoveInMonth");
            rows.add(new SupplySheetInput.HousingType(key(row, "key"), null, null, name,
                    complexId, housingTypeId, null, type, area, decimal(row, "supplyArea"),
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

    /** 이름과 전용면적이 모두 같은 단지 주택형. 없으면 면적만 적힌 표기를 면적으로 찾는다. */
    private List<Long> matchingTypeIds(long complexId, String type, BigDecimal area,
            List<HousingTypeAreas.Announced> others) {
        var complexTypes = types.findAllByHousingComplexIdIn(List.of(complexId));
        var matches = complexTypes.stream()
                .filter(t -> type.equals(t.getName()) && area != null && t.getExclusiveArea().compareTo(area) == 0)
                .toList();
        if (matches.isEmpty()) {
            matches = HousingTypeAreas.areaOnlyPick(complexTypes, type, area, others).stream().toList();
        }
        return matches.stream().map(HousingType::getId).toList();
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

    /** 공급표 단지명(PDF 단지)마다 이은 단지와, 그 가운데 이번에 새로 등록한 단지의 ID와 이름. */
    private record Complexes(Map<String, ComplexResolution> bySheetName, Map<Long, String> registered) { }

    /**
     * 모든 공고문 단지가 단지 하나로 정해져야 한다({@link AutoPublicationCheck#verifyComplexes}). 등록된 단지가 없는 것만 남았으면
     * 등록한 뒤 다시 찾는다. 다시 찾은 결과로 이어서, 같은 주소의 다음 공고도 이 단지를 찾는다는 것까지 확인한다.
     */
    private Complexes pdfComplexes(Workspace workspace, JsonNode data, List<JsonNode> housingTypes,
            RentalType rentalType, Located located) {
        var overviews = data.path("complexes").valueStream().map(item -> new PdfComplexes.Overview(
                item.path("sourceComplexName").asString(""), item.path("address").asString(null),
                integer(item, "totalHouseholdCount"), integer(item, "parkingCount"))).toList();
        var pdf = PdfComplexes.read(overviews, housingTypes.stream().map(PublicationCorrection::pdfName).toList());
        long id = workspace.detail().summary().id();
        var found = complexLinking.resolve(id, rentalType, pdf, located.parcels());
        Map<Long, String> registered = Map.of();
        var unregistered = found.complexes().stream()
                .filter(complex -> complex.outcome() == ComplexOutcome.NEW).toList();
        if (!unregistered.isEmpty() && onlyRegistrationLeft(found)) {
            verify(found, Set.of(ComplexOutcome.LINKED, ComplexOutcome.NEW));
            var current = workspace.detail().data();
            registered = newComplexes.register(new NewComplexRegistration.Notice(id, current.name(),
                    current.agencyCode(), rentalType, pdf), unregistered, located.newPlaces());
            found = complexLinking.resolve(id, rentalType, pdf, located.parcels());
        }
        verify(found, Set.of(ComplexOutcome.LINKED));
        Map<String, ComplexResolution> byName = new LinkedHashMap<>();
        found.complexes().forEach(resolution -> byName.put(resolution.sheetName(), resolution));
        return new Complexes(byName, registered);
    }

    /** 사람이 골라야 하는 단지(CHOOSE·CONFLICT)가 하나라도 있으면 어차피 보류하므로 새 단지도 등록하지 않는다. */
    private static boolean onlyRegistrationLeft(ComplexResolutions found) {
        return found.complexes().stream().map(ComplexResolution::outcome)
                .allMatch(outcome -> outcome == ComplexOutcome.LINKED || outcome == ComplexOutcome.NEW);
    }

    private static void verify(ComplexResolutions found, Set<ComplexOutcome> settled) {
        verifyComplexes(found.missingFromSheet(), found.complexes().stream()
                .map(resolution -> new NoticeComplex(resolution.name(), settled.contains(resolution.outcome()),
                        resolution.reason())).toList());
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
